package io.specmatic.gradle.vuln

import io.specmatic.gradle.vuln.scanner.ScanTarget
import io.specmatic.gradle.vuln.scanner.ScanTargetKind
import io.specmatic.gradle.vuln.scanner.VulnScannerType
import java.io.File
import javax.inject.Inject
import org.gradle.api.Project
import org.gradle.api.provider.Property
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.jvm.tasks.Jar
import org.gradle.plugins.signing.Sign
import org.gradle.process.ExecOperations
import org.gradle.api.tasks.CacheableTask

@CacheableTask
abstract class RootFSVulnScanTask
    @Inject
    constructor(execLauncher: ExecOperations) : AbstractVulnScanTask(execLauncher) {
        @get:InputDirectory
        @get:PathSensitive(PathSensitivity.RELATIVE)
        abstract val inputDir: Property<File>

        override fun scanTarget(): ScanTarget = ScanTarget(ScanTargetKind.ROOTFS, inputDir.get().path)
    }

internal fun Project.createJarVulnScanTask() {
    val scanTaskName = "vulnScanJar"
    val updateDatabaseTask = updateVulnerabilityDatabaseTask()
    VulnScannerType.entries.forEach { scannerType ->
        val scannerName = if (scannerType == VulnScannerType.TRIVY) "Trivy" else ""
        tasks.register("$scanTaskName$scannerName" + "Scan", RootFSVulnScanTask::class.java) {
            dependsOn(updateDatabaseTask)
            dependsOn("assemble")
            dependsOn(tasks.withType(Jar::class.java))
            dependsOn(tasks.withType(Sign::class.java))
            scannerTool.set(scannerType)
            configureScannerSelection(this, scannerType)
            configureScannerState(scannerType)
            skipVulnValidation.set(project.providers.gradleProperty("skipVulnValidation").map { it == "true" }.orElse(false))
            inputDir.set(
                project.layout.buildDirectory
                    .file("libs")
                    .get()
                    .asFile
            )
            reportsDir.set(
                project.layout.buildDirectory
                    .get()
                    .asFile
                    .resolve("reports/vulnerabilities/${scannerType.name.lowercase()}/jars")
            )
        }
    }
}
