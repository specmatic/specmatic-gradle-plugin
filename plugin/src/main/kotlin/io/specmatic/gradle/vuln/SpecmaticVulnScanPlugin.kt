package io.specmatic.gradle.vuln

import groovy.json.JsonOutput
import groovy.json.JsonSlurper
import io.specmatic.gradle.tasks.SpecmaticAggregateTask
import io.specmatic.gradle.vuln.scanner.VulnScannerType
import java.io.File
import java.io.Serializable
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.transform.TransformerFactory
import javax.xml.transform.dom.DOMSource
import javax.xml.transform.stream.StreamResult
import org.cyclonedx.gradle.CyclonedxDirectTask
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.provider.ListProperty
import org.w3c.dom.Document
import org.w3c.dom.Element
import org.w3c.dom.Node

data class SbomCpeComponent(
    val bomRef: String,
    val name: String,
    val version: String,
    val cpe: String,
    val type: String = "application",
) : Serializable

abstract class SpecmaticSbomExtension {
    abstract val includeConfigs: ListProperty<String>
    abstract val cpeComponents: ListProperty<SbomCpeComponent>

    init {
        includeConfigs.convention(emptyList())
        cpeComponents.convention(emptyList())
    }

    fun includeConfigs(vararg names: String) {
        includeConfigs.addAll(*names)
    }

    fun cpeComponent(
        bomRef: String,
        name: String,
        version: String,
        cpe: String,
        type: String = "application",
    ) {
        cpeComponents.add(
            SbomCpeComponent(
                bomRef = bomRef,
                name = name,
                version = version,
                cpe = cpe,
                type = type,
            ),
        )
    }
}

internal fun Project.disableVulnScanTasks() {
    tasks.withType(AbstractVulnScanTask::class.java).configureEach {
        enabled = false
        setDependsOn(emptyList<Any>())
        reportsDir.set(layout.buildDirectory.dir("reports/vulnerabilities/disabled/$name").get().asFile)
    }
}

class SpecmaticVulnScanPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        target.updateVulnerabilityDatabaseTask()
        val root = target.rootProject
        val vulnScan =
            if (root.tasks.findByName("vulnScan") == null) {
                root.tasks.register("vulnScan", SpecmaticAggregateTask::class.java) {
                    group = "verification"
                    description = "Runs all vulnerability scans in this build"
                }
            } else {
                root.tasks.named("vulnScan", SpecmaticAggregateTask::class.java)
            }
        val aggregateReport =
            if (root.tasks.findByName("aggregateVulnerabilityReport") == null) {
                root.tasks.register("aggregateVulnerabilityReport", AggregateVulnerabilityReportTask::class.java) {
                    group = "verification"
                    description = "Combines vulnerability reports from all scanners and projects"
                    rootProjectDirectory.set(root.layout.projectDirectory)
                    reportFile.set(root.layout.buildDirectory.file("reports/vulnerabilities/report.txt"))
                    reportFiles.from(
                        root.allprojects.flatMap { project ->
                            VulnScannerType.entries.flatMap { scanner ->
                                listOf("jars", "sbom", "image").map { target ->
                                    project.layout.buildDirectory
                                        .file("reports/vulnerabilities/${scanner.name.lowercase()}/$target/report.txt")
                                        .get()
                                        .asFile
                                }
                            }
                        },
                    )
                }
            } else {
                root.tasks.named("aggregateVulnerabilityReport", AggregateVulnerabilityReportTask::class.java)
            }
        vulnScan.configure { finalizedBy(aggregateReport) }
        target.tasks.withType(AbstractVulnScanTask::class.java).all {
            val scanTask = this
            val rootGrypeConfig = root.layout.projectDirectory.file(".grype.yaml")
            if (rootGrypeConfig.asFile.isFile) {
                grypeConfigFile.set(rootGrypeConfig)
            }
            vulnScan.configure { dependsOn(scanTask) }
            scanTask.finalizedBy(aggregateReport)
            aggregateReport.configure { mustRunAfter(scanTask) }
        }
        target.tasks.named("check") { dependsOn(vulnScan) }

        val sbomExtension = target.extensions.create("specmaticSbom", SpecmaticSbomExtension::class.java)
        val bomJsonOutput = target.layout.buildDirectory.file("reports/cyclonedx/bom.json")

        target.tasks.register("cyclonedxBom", CyclonedxDirectTask::class.java) {
            group = "Reporting"
            description = "Generates a CycloneDX compliant Software Bill of Materials (SBOM)"

            includeBomSerialNumber.set(false)
            jsonOutput.set(bomJsonOutput.get().asFile)
            xmlOutput.set(
                project.layout.buildDirectory
                    .get()
                    .asFile
                    .resolve("reports/cyclonedx/bom.xml"),
            )

            includeConfigs.set(
                sbomExtension.includeConfigs.map { extra ->
                    (listOf("runtimeClasspath") + extra).distinct()
                },
            )

            inputs.property("extraSbomCpeComponents", sbomExtension.cpeComponents)

            val xmlOutputFileProvider = xmlOutput
            val jsonOutputFileProvider = jsonOutput
            val cpeComponentsProvider = sbomExtension.cpeComponents
            doLast {
                val components = cpeComponentsProvider.get()
                jsonOutputFileProvider.orNull?.asFile?.let { appendCpeComponents(it, components) }
                xmlOutputFileProvider.orNull?.asFile?.let { appendXmlCpeComponents(it, components) }
            }
        }

        target.createSBOMVulnScanTask()
        target.createJarVulnScanTask()
    }
}

internal fun appendCpeComponents(bomFile: File, extraComponents: List<SbomCpeComponent>) {
    if (extraComponents.isEmpty() || !bomFile.isFile) return
    @Suppress("UNCHECKED_CAST")
    val bom = JsonSlurper().parse(bomFile) as MutableMap<String, Any?>
    @Suppress("UNCHECKED_CAST")
    val components = (bom["components"] as? MutableList<Map<String, Any?>>) ?: mutableListOf<Map<String, Any?>>().also {
        bom["components"] = it
    }
    var updated = false
    extraComponents.forEach { component ->
        if (components.none { it["bom-ref"] == component.bomRef }) {
            components.add(
                linkedMapOf(
                    "type" to component.type,
                    "bom-ref" to component.bomRef,
                    "name" to component.name,
                    "version" to component.version,
                    "cpe" to component.cpe,
                ),
            )
            updated = true
        }
    }
    if (updated) {
        bomFile.writeText(JsonOutput.prettyPrint(JsonOutput.toJson(bom)))
    }
}

internal fun appendXmlCpeComponents(bomFile: File, extraComponents: List<SbomCpeComponent>) {
    if (extraComponents.isEmpty() || !bomFile.isFile) return
    val document = secureXmlParser().parse(bomFile)
    val components = findOrCreateComponents(document)
    val namespace = document.documentElement.namespaceURI
    val existing = document.getElementsByTagNameNS(namespace, "component")
    val references = (0 until existing.length).map { (existing.item(it) as Element).getAttribute("bom-ref") }.toMutableSet()
    extraComponents.forEach { component ->
        if (references.add(component.bomRef)) {
            val element = document.createElementNS(namespace, "component").apply {
                setAttribute("type", component.type)
                setAttribute("bom-ref", component.bomRef)
            }
            listOf("name" to component.name, "version" to component.version, "cpe" to component.cpe).forEach { (name, value) ->
                element.appendChild(document.createElementNS(namespace, name).apply { textContent = value })
            }
            components.appendChild(element)
        }
    }
    TransformerFactory.newInstance().apply {
        setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "")
        setAttribute(XMLConstants.ACCESS_EXTERNAL_STYLESHEET, "")
    }.newTransformer().transform(DOMSource(document), StreamResult(bomFile))
}

private fun secureXmlParser() = DocumentBuilderFactory.newInstance().apply {
    isNamespaceAware = true
    setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
    setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "")
    setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "")
}.newDocumentBuilder()

private fun findOrCreateComponents(document: Document): Node {
    val root = document.documentElement
    val namespace = root.namespaceURI
    val children = (0 until root.childNodes.length).map { root.childNodes.item(it) }
    val components = children.firstOrNull { it.localName == "components" }
        ?: document.createElementNS(namespace, "components").also { element ->
            // CycloneDX requires components after metadata and before the remaining sections.
            val nextSection = children.firstOrNull { it.nodeType == Node.ELEMENT_NODE && it.localName != "metadata" }
            root.insertBefore(element, nextSection)
        }
    return components
}
