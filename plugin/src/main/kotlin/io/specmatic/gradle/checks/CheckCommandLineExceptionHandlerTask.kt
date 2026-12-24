package io.specmatic.gradle.checks

import org.gradle.api.DefaultTask
import org.gradle.api.Project
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.FileCollection
import org.gradle.api.provider.Property
import org.gradle.api.provider.SetProperty
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.TaskProvider
import org.gradle.kotlin.dsl.register
import org.gradle.work.DisableCachingByDefault
import java.io.File

@DisableCachingByDefault(because = "Fast in-memory source scan with no output files")
abstract class CheckCommandLineExceptionHandlerTask : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sourceFiles: ConfigurableFileCollection

    @get:Input
    abstract val projectRootPath: Property<String>

    @get:Input
    abstract val allowlist: SetProperty<String>

    @TaskAction
    fun verify() {
        val rootDir = File(projectRootPath.get())
        val allowedPaths = allowlist.get()
        val rawConstructor = Regex("""\bCommandLine\(""")
        val violations =
            sourceFiles.files.flatMap { source ->
                val relativePath = source.relativeTo(rootDir).path.replace('\\', '/')
                if (relativePath in allowedPaths) return@flatMap emptyList()
                source.readLines().mapIndexedNotNull { index, line ->
                    val trimmed = line.trim()
                    if (trimmed.startsWith("//") || trimmed.startsWith("*")) return@mapIndexedNotNull null
                    if (!rawConstructor.containsMatchIn(line)) return@mapIndexedNotNull null
                    "$relativePath:${index + 1}: $trimmed"
                }
            }

        check(violations.isEmpty()) {
            "Use specmaticCommandLine(...) instead of CommandLine(...) so execution errors go through " +
                "SpecmaticExecutionExceptionHandler:\n${violations.joinToString("\n")}"
        }
    }
}

fun Project.registerCommandLineExceptionHandlerCheck(
    sources: FileCollection,
    allowlist: Set<String> = emptySet(),
    wireTestTaskOf: Project? = this,
): TaskProvider<CheckCommandLineExceptionHandlerTask> {
    val checkTask =
        tasks.register<CheckCommandLineExceptionHandlerTask>("checkCommandLineExceptionHandler") {
            group = "verification"
            description = "Checks that Picocli CommandLine instances are created via specmaticCommandLine(...)."
            sourceFiles.from(sources)
            projectRootPath.set(projectDir.absolutePath)
            this.allowlist.set(allowlist)
        }
    wireTestTaskOf?.tasks?.named("test") {
        dependsOn(checkTask)
    }
    return checkTask
}
