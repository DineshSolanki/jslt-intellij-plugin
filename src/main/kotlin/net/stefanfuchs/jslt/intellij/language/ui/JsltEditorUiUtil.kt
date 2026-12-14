package net.stefanfuchs.jslt.intellij.language.ui

import com.intellij.openapi.editor.ex.EditorEx
import com.intellij.ui.LanguageTextField
import com.intellij.util.ui.JBUI

/**
 * Configures [LanguageTextField] to act as a clean, fast, native IntelliJ editor
 * with line numbers and folding, without wrapping it in a nested JBScrollPane.
 */
object JsltEditorUiUtil {

    fun configureEditor(field: LanguageTextField, viewer: Boolean = false): LanguageTextField {
        field.isViewer = viewer
        field.setOneLineMode(false)
        field.border = JBUI.Borders.empty()
        field.addSettingsProvider { editor: EditorEx ->
            editor.isViewer = viewer
            editor.settings.apply {
                isLineNumbersShown = true
                isFoldingOutlineShown = true
                isLineMarkerAreaShown = false
                isIndentGuidesShown = true
                isWhitespacesShown = false
                isUseSoftWraps = false
                additionalLinesCount = 2
                additionalColumnsCount = 2
            }
            editor.scrollPane.border = JBUI.Borders.empty()
        }
        return field
    }
}
