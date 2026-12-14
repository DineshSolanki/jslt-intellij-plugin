package net.stefanfuchs.jslt.intellij.language.execution

import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.roots.ProjectRootManager
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.openapi.vfs.VirtualFileManager
import com.schibsted.spt.data.jslt.JsltException
import com.schibsted.spt.data.jslt.Parser
import com.schibsted.spt.data.jslt.ResourceResolver
import com.schibsted.spt.data.jslt.impl.ExperimentalModule
import net.stefanfuchs.jslt.intellij.language.spi.JsltCustomFunctionProvider
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.io.File
import java.io.InputStreamReader
import java.io.StringReader
import java.nio.charset.StandardCharsets

/**
 * Shared JSLT compilation & execution helper with relative + classpath import resolution,
 * external variables support, experimental module toggle, and JSON path inspection.
 */
object JsltRunner {

    private val objectMapper = JsonMapper.builder().build()

    sealed class ExecutionResult {
        data class Success(val formattedJson: String, val elapsedMs: Long) : ExecutionResult()
        data class Failure(val errorType: String, val message: String) : ExecutionResult()
    }

    fun execute(
        jsltText: String,
        jsonText: String,
        jsltFile: VirtualFile? = null,
        externalVarsJson: String = "{}",
        enableExperimental: Boolean = false,
        project: Project? = null
    ): ExecutionResult {
        if (jsltText.isBlank()) {
            return ExecutionResult.Failure("ValidationError", "JSLT transformation cannot be empty.")
        }
        if (jsonText.isBlank()) {
            return ExecutionResult.Failure("ValidationError", "JSON input cannot be empty.")
        }

        val start = System.currentTimeMillis()
        return try {
            val baseDir = jsltFile?.parent
            var parser = Parser(StringReader(jsltText))
                .withSource(jsltFile?.name ?: "<inline>")
                .withResourceResolver(createResourceResolver(baseDir, project))
            if (enableExperimental) {
                parser = parser.withNamedModules(
                    hashMapOf<String, com.schibsted.spt.data.jslt.Module>(
                        ExperimentalModule.URI to ExperimentalModule()
                    )
                )
            }
            if (project != null) {
                val extraFunctions = JsltCustomFunctionProvider.EP_NAME.extensionList
                    .flatMap { it.getFunctions(project) }
                if (extraFunctions.isNotEmpty()) {
                    parser = parser.withFunctions(extraFunctions)
                }
            }
            val expr = parser.compile()
            val inputNode = objectMapper.readTree(jsonText)
            val varsMap = parseExternalVariables(externalVarsJson)
            val resultNode = if (varsMap.isEmpty()) {
                expr.apply(inputNode)
            } else {
                expr.apply(varsMap, inputNode)
            }
            val pretty = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(resultNode)
            ExecutionResult.Success(pretty, System.currentTimeMillis() - start)
        } catch (e: JsltException) {
            ExecutionResult.Failure("JsltException", e.message ?: "JSLT evaluation failed")
        } catch (e: Exception) {
            ExecutionResult.Failure(e.javaClass.simpleName, e.message ?: "Unexpected error")
        }
    }

    private fun parseExternalVariables(externalVarsJson: String): Map<String, JsonNode> {
        if (externalVarsJson.isBlank() || externalVarsJson.trim() == "{}") return emptyMap()
        val node = objectMapper.readTree(externalVarsJson)
        if (!node.isObject) {
            throw IllegalArgumentException("External variables must be a JSON object, e.g. {\"headers\": {}}")
        }
        val map = mutableMapOf<String, JsonNode>()
        for (key in node.propertyNames()) {
            map[key] = node.get(key)
        }
        return map
    }

    private fun createResourceResolver(baseDir: VirtualFile?, project: Project?): ResourceResolver {
        return ResourceResolver { resourcePath ->
            if (resourcePath.startsWith("classpath:")) {
                val cpPath = resourcePath.removePrefix("classpath:").trimStart('/')
                if (project != null) {
                    for (root in ProjectRootManager.getInstance(project).contentSourceRoots) {
                        val found = root.findFileByRelativePath(cpPath)
                        if (found != null && found.exists()) {
                            return@ResourceResolver InputStreamReader(found.inputStream, StandardCharsets.UTF_8)
                        }
                    }
                }
                val stream = JsltRunner::class.java.classLoader.getResourceAsStream(cpPath)
                    ?: throw JsltException("Cannot resolve classpath JSLT import: '$resourcePath'")
                return@ResourceResolver InputStreamReader(stream, StandardCharsets.UTF_8)
            }

            if (baseDir != null) {
                val resolvedVf = baseDir.findFileByRelativePath(resourcePath)
                if (resolvedVf != null && resolvedVf.exists()) {
                    return@ResourceResolver InputStreamReader(resolvedVf.inputStream, StandardCharsets.UTF_8)
                }
                val ioFile = File(baseDir.path, resourcePath)
                if (ioFile.isFile) {
                    return@ResourceResolver ioFile.reader(StandardCharsets.UTF_8)
                }
            }
            val resourceStream = JsltRunner::class.java.classLoader.getResourceAsStream(resourcePath)
                ?: throw JsltException("Cannot resolve JSLT import: '$resourcePath'")
            InputStreamReader(resourceStream, StandardCharsets.UTF_8)
        }
    }

    data class JsonFieldSuggestion(
        val name: String,
        val typeText: String,
        val samplePreview: String?
    )

    /**
     * Resolves sample input JSON for a JSLT file (paired file -> inline Preview JSON -> sibling .json)
     * and returns field suggestions with type and sample value previews at [pathSegments].
     */
    fun getJsonSuggestions(
        project: Project,
        jsltFile: VirtualFile,
        pathSegments: List<String>
    ): List<JsonFieldSuggestion> {
        val settings = JsltExecutionSettings.getInstance(project)
        val root = resolveSampleJsonRoot(settings, jsltFile) ?: return emptyList()
        return extractSuggestionsAtPath(root, pathSegments)
    }

    /**
     * Returns field suggestions from the paired External Vars JSON for `$varName.<field>` completion.
     */
    fun getExternalVarSuggestions(
        project: Project,
        jsltFile: VirtualFile,
        varName: String,
        pathSegments: List<String>
    ): List<JsonFieldSuggestion> {
        return try {
            val extJson = JsltExecutionSettings.getInstance(project).getExternalVarsJson(jsltFile.path)
            if (extJson.isBlank() || extJson.trim() == "{}") return emptyList()
            val root = objectMapper.readTree(extJson) ?: return emptyList()
            extractSuggestionsAtPath(root, listOf(varName) + pathSegments)
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun resolveSampleJsonRoot(settings: JsltExecutionSettings, jsltFile: VirtualFile): JsonNode? {
        val pairedPath = settings.getPairedJsonPath(jsltFile.path)
        if (!pairedPath.isNullOrBlank()) {
            val vf = findVirtualFile(pairedPath)
            if (vf != null) {
                parseJsonVirtualFile(vf)?.let { return it }
            }
        }
        val inlineJson = settings.getInlineInputJson(jsltFile.path)
        if (inlineJson.isNotBlank()) {
            try {
                objectMapper.readTree(inlineJson)?.let { return it }
            } catch (_: Exception) {
            }
        }
        // Fallback: first .json file in the same directory as the .jslt file
        val siblingJson = jsltFile.parent?.children
            ?.firstOrNull { !it.isDirectory && it.extension.equals("json", ignoreCase = true) }
        if (siblingJson != null) {
            return parseJsonVirtualFile(siblingJson)
        }
        return null
    }

    private fun parseJsonVirtualFile(vf: VirtualFile): JsonNode? {
        return try {
            val cachedDoc = FileDocumentManager.getInstance().getCachedDocument(vf)
            if (cachedDoc != null) {
                objectMapper.readTree(cachedDoc.text)
            } else {
                vf.inputStream.use { objectMapper.readTree(it) }
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun extractSuggestionsAtPath(root: JsonNode, pathSegments: List<String>): List<JsonFieldSuggestion> {
        var current: JsonNode? = root
        for (segment in pathSegments) {
            current = when {
                current == null -> null
                current.isArray && current.size() > 0 -> current.get(0)?.get(segment)
                current.isObject -> current.get(segment)
                else -> null
            }
        }
        if (current != null && current.isArray && current.size() > 0) {
            current = current.get(0)
        }
        if (current == null || !current.isObject) return emptyList()

        return current.propertyNames().map { key ->
            val child = current.get(key)
            val typeText = when {
                child == null || child.isNull -> "null"
                child.isString -> "string"
                child.isNumber -> "number"
                child.isBoolean -> "boolean"
                child.isArray -> "array[${child.size()}]"
                child.isObject -> "object"
                else -> "json"
            }
            val preview = when {
                child == null || child.isNull -> "null"
                child.isString -> "\"${child.asString().take(24)}\""
                child.isNumber || child.isBoolean -> child.toString()
                else -> null
            }
            JsonFieldSuggestion(key, typeText, preview)
        }.toList()
    }

    /**
     * Reads the paired JSON file (if any) and returns field names at the given dot-separated path.
     */
    fun getJsonKeysAtPath(jsonFilePath: String, pathSegments: List<String>): List<String> {
        val vf = findVirtualFile(jsonFilePath) ?: return emptyList()
        return getJsonKeysAtPath(vf, pathSegments)
    }

    internal fun findVirtualFile(path: String): VirtualFile? {
        return LocalFileSystem.getInstance().findFileByPath(path)
            ?: VirtualFileManager.getInstance().findFileByUrl("temp://$path")
    }

    fun getJsonKeysAtPath(vf: VirtualFile, pathSegments: List<String>): List<String> {
        val root = parseJsonVirtualFile(vf) ?: return emptyList()
        return extractSuggestionsAtPath(root, pathSegments).map { it.name }
    }
}
