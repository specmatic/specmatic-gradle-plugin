package io.specmatic.gradle.vuln

import groovy.json.JsonSlurper
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.cyclonedx.gradle.CyclonedxDirectTask
import org.gradle.testfixtures.ProjectBuilder
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class SbomCpeComponentsTest {
    @TempDir
    lateinit var directory: File

    @Test
    fun `postprocessing respects custom output paths and disabled formats`() {
        val project = ProjectBuilder.builder().withProjectDir(directory).build()
        project.plugins.apply("java")
        project.plugins.apply(SpecmaticVulnScanPlugin::class.java)
        val extension = project.extensions.getByType(SpecmaticSbomExtension::class.java)
        extension.cpeComponent("native-protoc", "protobuf", "3.23.4", "example-cpe")
        val task = project.tasks.getByName("cyclonedxBom") as CyclonedxDirectTask
        val json = File(directory, "custom.json").apply { writeText("""{"components":[]}""") }
        task.jsonOutput.set(json)
        task.xmlOutput.unset()
        task.xmlOutput.unsetConvention()
        task.actions.last().execute(task)
        val components = (JsonSlurper().parse(json) as Map<*, *>)["components"] as List<*>
        assertEquals("native-protoc", (components.single() as Map<*, *>)["bom-ref"])

        val xml = File(directory, "custom.xml").apply {
            writeText("""<bom xmlns="http://cyclonedx.org/schema/bom/1.6"><dependencies/></bom>""")
        }
        task.jsonOutput.unset()
        task.jsonOutput.unsetConvention()
        task.xmlOutput.set(xml)
        task.actions.last().execute(task)
        val root = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
            .newDocumentBuilder().parse(xml).documentElement
        val sections = (0 until root.childNodes.length).map { root.childNodes.item(it) }
            .filter { it.nodeType == org.w3c.dom.Node.ELEMENT_NODE }.map { it.localName }
        assertEquals(listOf("components", "dependencies"), sections)
        assertEquals("native-protoc", (root.getElementsByTagNameNS("*", "component").item(0) as org.w3c.dom.Element).getAttribute("bom-ref"))
    }

    @Test
    fun `JSON and XML include the same extra components without duplicates`() {
        val json = File(directory, "bom.json").apply { writeText("""{"components":[]}""") }
        val xml = File(directory, "bom.xml").apply {
            writeText("""<bom xmlns="http://cyclonedx.org/schema/bom/1.6"><components/></bom>""")
        }
        val extra = listOf(SbomCpeComponent("native-protoc", "protobuf", "3.23.4", "cpe:2.3:a:google:protobuf:3.23.4:*:*:*:*:*:*:*"))
        repeat(2) {
            appendCpeComponents(json, extra)
            appendXmlCpeComponents(xml, extra)
        }
        val jsonComponents = (JsonSlurper().parse(json) as Map<*, *>)["components"] as List<*>
        val xmlComponents = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
            .newDocumentBuilder().parse(xml).getElementsByTagNameNS("*", "component")
        assertEquals(1, jsonComponents.size)
        assertEquals(1, xmlComponents.length)
        val element = xmlComponents.item(0) as org.w3c.dom.Element
        val component = jsonComponents.single() as Map<*, *>
        assertEquals(component["bom-ref"], element.getAttribute("bom-ref"))
        assertEquals(component["type"], element.getAttribute("type"))
        listOf("name", "version", "cpe").forEach { name ->
            assertEquals(component[name], element.getElementsByTagNameNS("*", name).item(0).textContent)
        }
    }
}
