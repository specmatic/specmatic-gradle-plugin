package io.specmatic.gradle.vuln

import io.specmatic.gradle.vuln.scanner.ScanTarget
import io.specmatic.gradle.vuln.scanner.ScanTargetKind
import io.specmatic.gradle.vuln.scanner.VulnScannerType
import javax.inject.Inject
import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.api.tasks.Input
import org.gradle.work.DisableCachingByDefault
import org.gradle.process.ExecOperations

@DisableCachingByDefault(because = "A Docker image tag can point to different image contents between builds")
abstract class ImageVulnScanTask
    @Inject
    constructor(execLauncher: ExecOperations) : AbstractVulnScanTask(execLauncher) {
        @get:Input
        var image: String? = null

        override fun scanTarget(): ScanTarget {
            if (image == null) {
                throw GradleException("image property not set")
            }
            return ScanTarget(ScanTargetKind.IMAGE, image!!)
        }
    }

internal fun Project.createDockerVulnScanTask(imageName: String) {
    val scanTaskName = "vulnScanDocker"
    val updateDatabaseTask = updateVulnerabilityDatabaseTask()
    VulnScannerType.entries.forEach { scannerType ->
        val scannerName = if (scannerType == VulnScannerType.TRIVY) "Trivy" else ""
        tasks.register("$scanTaskName$scannerName" + "Scan", ImageVulnScanTask::class.java) {
            dependsOn(updateDatabaseTask)
            dependsOn("dockerBuild")
            image = imageName
            scannerTool.set(scannerType)
            configureScannerSelection(this, scannerType)
            configureScannerState(scannerType)
            skipVulnValidation.set(project.providers.gradleProperty("skipVulnValidation").map { it == "true" }.orElse(false))
            reportsDir.set(
                project.layout.buildDirectory
                    .get()
                    .asFile
                    .resolve("reports/vulnerabilities/${scannerType.name.lowercase()}/image")
            )
        }
    }
}
