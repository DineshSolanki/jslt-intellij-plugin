package net.stefanfuchs.jslt.intellij.language.spi

import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.extensions.ExtensionPointName
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VirtualFile
import com.schibsted.spt.data.jslt.Function
import javax.swing.Icon

/**
 * Extension point allowing add-on modules (such as JSLT Studio Pro) to supply
 * custom [Function] implementations at JSLT execution time.
 */
interface JsltCustomFunctionProvider {
    fun getFunctions(project: Project): List<Function>

    companion object {
        val EP_NAME: ExtensionPointName<JsltCustomFunctionProvider> =
            ExtensionPointName.create("net.stefanfuchs.jslt.intellij.language.jslt-intellij-plugin.customFunctionProvider")
    }
}

/**
 * Safe host context exposed by the JSLT Preview tool window to extension actions.
 */
interface JsltPreviewContext {
    val project: Project
    fun getCurrentJsltFile(): VirtualFile?
    fun getInputJson(): String
    fun getExternalVarsJson(): String
    fun setExternalVarsJson(json: String)
    fun getExpectedJson(): String
    fun isExperimentalEnabled(): Boolean
    fun setStatus(icon: Icon, message: String, isError: Boolean = false)
    fun scheduleRun()
}

/**
 * Extension point allowing add-on modules to contribute toolbar actions to the JSLT Preview panel.
 */
interface JsltPreviewActionProvider {
    fun createActions(context: JsltPreviewContext): List<AnAction>

    companion object {
        val EP_NAME: ExtensionPointName<JsltPreviewActionProvider> =
            ExtensionPointName.create("net.stefanfuchs.jslt.intellij.language.jslt-intellij-plugin.previewActionProvider")
    }
}
