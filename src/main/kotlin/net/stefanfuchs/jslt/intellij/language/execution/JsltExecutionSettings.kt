package net.stefanfuchs.jslt.intellij.language.execution

import com.intellij.openapi.components.PersistentStateComponent
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.State
import com.intellij.openapi.components.Storage
import com.intellij.openapi.project.Project
import com.intellij.util.xmlb.XmlSerializerUtil

/**
 * Persists JSLT execution preferences per project, including paired JSON files,
 * external runtime variables, expected output for diffing, custom Java functions,
 * and experimental module toggle.
 */
@Service(Service.Level.PROJECT)
@State(name = "JsltExecutionSettings", storages = [Storage("jsltSettings.xml")])
class JsltExecutionSettings : PersistentStateComponent<JsltExecutionSettings.State> {

    data class State(
        var pairedJsonByJslt: MutableMap<String, String> = mutableMapOf(),
        var inlineInputJsonByJslt: MutableMap<String, String> = mutableMapOf(),
        var externalVarsJsonByJslt: MutableMap<String, String> = mutableMapOf(),
        var expectedJsonByJslt: MutableMap<String, String> = mutableMapOf(),
        var autoRunPreview: Boolean = true,
        var enableExperimentalModule: Boolean = false,
        var knownExternalVariables: MutableList<String> = mutableListOf(
            "headers", "exchange", "properties", "variables"
        ),
        var customFunctions: MutableList<String> = mutableListOf()
    )

    private var myState = State()

    override fun getState(): State = myState

    override fun loadState(state: State) {
        XmlSerializerUtil.copyBean(state, myState)
    }

    fun getPairedJsonPath(jsltPath: String): String? = myState.pairedJsonByJslt[jsltPath]

    fun setPairedJsonPath(jsltPath: String, jsonPath: String?) {
        if (jsonPath.isNullOrBlank()) {
            myState.pairedJsonByJslt.remove(jsltPath)
        } else {
            myState.pairedJsonByJslt[jsltPath] = jsonPath
        }
    }

    fun getInlineInputJson(jsltPath: String): String =
        myState.inlineInputJsonByJslt[jsltPath] ?: ""

    fun setInlineInputJson(jsltPath: String, json: String) {
        if (json.isBlank() || json.trim() == "{}") {
            myState.inlineInputJsonByJslt.remove(jsltPath)
        } else {
            myState.inlineInputJsonByJslt[jsltPath] = json
        }
    }

    fun getExternalVarsJson(jsltPath: String): String =
        myState.externalVarsJsonByJslt[jsltPath] ?: "{}"

    fun setExternalVarsJson(jsltPath: String, json: String) {
        if (json.isBlank() || json.trim() == "{}") {
            myState.externalVarsJsonByJslt.remove(jsltPath)
        } else {
            myState.externalVarsJsonByJslt[jsltPath] = json
        }
    }

    fun getExpectedJson(jsltPath: String): String =
        myState.expectedJsonByJslt[jsltPath] ?: ""

    fun setExpectedJson(jsltPath: String, json: String) {
        if (json.isBlank()) {
            myState.expectedJsonByJslt.remove(jsltPath)
        } else {
            myState.expectedJsonByJslt[jsltPath] = json
        }
    }

    var autoRunPreview: Boolean
        get() = myState.autoRunPreview
        set(value) { myState.autoRunPreview = value }

    var enableExperimentalModule: Boolean
        get() = myState.enableExperimentalModule
        set(value) { myState.enableExperimentalModule = value }

    var knownExternalVariables: MutableList<String>
        get() = myState.knownExternalVariables
        set(value) { myState.knownExternalVariables = value }

    var customFunctions: MutableList<String>
        get() = myState.customFunctions
        set(value) { myState.customFunctions = value }

    companion object {
        val CAMEL_PRESET_VARIABLES = listOf("headers", "exchange", "properties", "variables")

        fun getInstance(project: Project): JsltExecutionSettings =
            project.getService(JsltExecutionSettings::class.java)
    }
}
