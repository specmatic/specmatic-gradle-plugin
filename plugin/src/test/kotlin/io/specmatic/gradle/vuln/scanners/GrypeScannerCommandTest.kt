package io.specmatic.gradle.vuln.scanners

import io.mockk.mockk
import io.specmatic.gradle.vuln.scanner.ScanTarget
import io.specmatic.gradle.vuln.scanner.ScanTargetKind
import io.specmatic.gradle.vuln.scanner.ScannerContext
import java.io.File
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class GrypeScannerCommandTest {
    @TempDir
    lateinit var tempDir: File

    @Test
    fun `includes -c flag when grypeConfigFile is configured`() {
        val configFile = tempDir.resolve(".grype.yaml").apply { writeText("ignore: []\n") }
        val command = GrypeScanner().commandFor(
            context = contextWith(configFile),
            target = ScanTarget(ScanTargetKind.SBOM, "build/reports/cyclonedx/bom.json"),
            format = "json",
            extraArgs = emptyList(),
        )

        val configIndex = command.indexOf("-c")
        assertTrue(configIndex >= 0)
        assertTrue(command[configIndex + 1] == configFile.absolutePath)
    }

    @Test
    fun `omits -c flag when grypeConfigFile is null`() {
        val command = GrypeScanner().commandFor(
            context = contextWith(null),
            target = ScanTarget(ScanTargetKind.SBOM, "build/reports/cyclonedx/bom.json"),
            format = "json",
            extraArgs = emptyList(),
        )

        assertFalse(command.contains("-c"))
    }

    private fun contextWith(grypeConfigFile: File?): ScannerContext = ScannerContext(
        logger = mockk(relaxed = true),
        projectPath = ":grpc",
        fileSystemOperations = mockk(relaxed = true),
        archiveOperations = mockk(relaxed = true),
        scannerHomeDir = tempDir,
        temporaryDir = tempDir,
        grypeConfigFile = grypeConfigFile,
    )
}
