package io.specmatic.gradle.checks

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.gradle.testfixtures.ProjectBuilder
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class CheckCommandLineExceptionHandlerTaskTest {
    @Test
    fun `passes when files use specmaticCommandLine or are allowlisted or commented`(@TempDir tempDir: File) {
        val allowed =
            tempDir.resolve("src/main/kotlin/Allowed.kt").apply {
                parentFile.mkdirs()
                writeText("fun build() = CommandLine(Any())\n")
            }
        val compliant =
            tempDir.resolve("src/main/kotlin/Compliant.kt").apply {
                writeText(
                    """
                    // CommandLine(Any())
                    /*
                     * CommandLine(Any())
                     */
                    fun build() = specmaticCommandLine(Any())
                    """.trimIndent(),
                )
            }
        val project = ProjectBuilder.builder().withProjectDir(tempDir).build()
        val task =
            project.registerCommandLineExceptionHandlerCheck(
                sources = project.files(allowed, compliant),
                allowlist = setOf("src/main/kotlin/Allowed.kt"),
                wireTestTaskOf = null,
            ).get()

        assertThatCode { task.verify() }.doesNotThrowAnyException()
    }

    @Test
    fun `fails and reports violations for raw CommandLine usage`(@TempDir tempDir: File) {
        val violating =
            tempDir.resolve("src/main/kotlin/BadCommand.kt").apply {
                parentFile.mkdirs()
                writeText("fun run() = CommandLine(Any()).execute()\n")
            }
        val project = ProjectBuilder.builder().withProjectDir(tempDir).build()
        val task =
            project.registerCommandLineExceptionHandlerCheck(
                sources = project.files(violating),
                wireTestTaskOf = null,
            ).get()

        assertThatThrownBy { task.verify() }
            .isInstanceOf(IllegalStateException::class.java)
            .hasMessageContaining("Use specmaticCommandLine(...)")
            .hasMessageContaining("src/main/kotlin/BadCommand.kt:1")
    }

    @Test
    fun `does not register task unless helper is called`(@TempDir tempDir: File) {
        val project = ProjectBuilder.builder().withProjectDir(tempDir).build()

        assertThat(project.tasks.findByName("checkCommandLineExceptionHandler")).isNull()
    }
}
