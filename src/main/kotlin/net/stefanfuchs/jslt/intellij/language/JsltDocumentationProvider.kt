package net.stefanfuchs.jslt.intellij.language

import com.intellij.lang.documentation.AbstractDocumentationProvider
import com.intellij.lang.documentation.DocumentationMarkup
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.util.text.HtmlChunk
import com.intellij.psi.PsiComment
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiWhiteSpace
import com.intellij.psi.util.PsiTreeUtil
import net.stefanfuchs.jslt.intellij.language.execution.JsltExecutionSettings
import net.stefanfuchs.jslt.intellij.language.psi.*

/**
 * Provides Quick Documentation (Ctrl+Q / hover) for JSLT built-in functions,
 * user-defined functions, let variables, function parameters, and external variables.
 */
class JsltDocumentationProvider : AbstractDocumentationProvider() {

    override fun getCustomDocumentationElement(
        editor: Editor,
        file: PsiFile,
        contextElement: PsiElement?,
        targetOffset: Int
    ): PsiElement? {
        if (contextElement == null) return null
        PsiTreeUtil.getParentOfType(contextElement, JsltFunctionName::class.java, false)?.let { return it }
        PsiTreeUtil.getParentOfType(contextElement, JsltVariableUsage::class.java, false)?.let { return it }
        return super.getCustomDocumentationElement(editor, file, contextElement, targetOffset)
    }

    override fun generateDoc(element: PsiElement?, originalElement: PsiElement?): String? {
        val target = element ?: originalElement ?: return null

        // 1. Function call (user-defined, imported, built-in, or experimental)
        if (target is JsltFunctionName) {
            val resolved = target.reference.resolve()
            if (resolved is JsltFunctionDeclNameDecl) {
                return generateDoc(resolved, originalElement)
            }
            val funcName = target.name ?: ""
            val spec = JsltBuiltinFunctions.getSpec(funcName)
            if (spec != null) return renderBuiltinDoc(spec)
            if (funcName in JsltExecutionSettings.getInstance(target.project).customFunctions) {
                return renderCustomFunctionDoc(funcName)
            }
            return null
        }

        // Fallback if originalElement is an IDENT leaf inside JsltFunctionName
        val parentFuncName = originalElement?.parent as? JsltFunctionName
        if (parentFuncName != null && target == originalElement) {
            return generateDoc(parentFuncName, originalElement)
        }

        // 2. Variable usage ($var)
        if (target is JsltVariableUsage) {
            val resolved = target.reference.resolve()
            if (resolved != null && resolved != target) {
                return generateDoc(resolved, originalElement)
            }
            val varName = target.name ?: return null
            if (varName in JsltExecutionSettings.getInstance(target.project).knownExternalVariables) {
                return buildString {
                    append(DocumentationMarkup.DEFINITION_START)
                    append("<code>$${escapeHtml(varName)}</code> (external runtime variable)")
                    append(DocumentationMarkup.DEFINITION_END)
                    append(DocumentationMarkup.CONTENT_START)
                    append("<p>Injected at runtime by the host environment (e.g. Apache Camel, NiFi, or Java <code>Expression.apply(vars, input)</code>).</p>")
                    append(DocumentationMarkup.CONTENT_END)
                }
            }
            return null
        }

        // 3. User-defined function declaration
        if (target is JsltFunctionDeclNameDecl) {
            val funcDecl = target.parent as? JsltFunctionDecl ?: return null
            return renderUserFunctionDoc(funcDecl)
        }

        // 4. Let variable declaration
        if (target is JsltLetVariableDecl) {
            val letAssign = target.parent as? JsltLetAssignment ?: return null
            return renderLetVariableDoc(letAssign)
        }

        // 5. Function parameter declaration
        if (target is JsltFunctionDeclParamDecl) {
            val funcDecl = target.parent?.parent as? JsltFunctionDecl
            val funcName = funcDecl?.name ?: "?"
            return buildString {
                append(DocumentationMarkup.DEFINITION_START)
                append("parameter <b>$${escapeHtml(target.name ?: "")}</b> of <code>${escapeHtml(funcName)}</code>")
                append(DocumentationMarkup.DEFINITION_END)
            }
        }

        return null
    }

    private fun renderBuiltinDoc(spec: JsltBuiltinFunctions.BuiltinFunctionSpec): String = buildString {
        append(DocumentationMarkup.DEFINITION_START)
        append("<code>${escapeHtml(spec.signature)}</code>")
        append(DocumentationMarkup.DEFINITION_END)
        append(DocumentationMarkup.CONTENT_START)
        append("<p>${escapeHtml(spec.description)}</p>")
        if (spec.example != null) {
            append("<pre><code>${escapeHtml(spec.example)}</code></pre>")
        }
        append(DocumentationMarkup.CONTENT_END)
        append(DocumentationMarkup.SECTIONS_START)
        append(DocumentationMarkup.SECTION_HEADER_START)
        append("Category:")
        append(DocumentationMarkup.SECTION_SEPARATOR)
        append("<p>${escapeHtml(spec.category)} (built-in)</p>")
        append(DocumentationMarkup.SECTION_END)
        append(DocumentationMarkup.SECTIONS_END)
    }

    private fun renderCustomFunctionDoc(funcName: String): String = buildString {
        append(DocumentationMarkup.DEFINITION_START)
        append("<code>${escapeHtml(funcName)}(...)</code>")
        append(DocumentationMarkup.DEFINITION_END)
        append(DocumentationMarkup.CONTENT_START)
        append("<p>Custom Java function configured in JSLT Settings.</p>")
        append(DocumentationMarkup.CONTENT_END)
    }

    private fun renderUserFunctionDoc(funcDecl: JsltFunctionDecl): String {
        val params = funcDecl.functionDeclParamList?.functionDeclParamDeclList
            ?.joinToString(", ") { it.name ?: "" } ?: ""
        val comment = extractPrecedingComments(funcDecl)
        return buildString {
            append(DocumentationMarkup.DEFINITION_START)
            append("<code>def ${escapeHtml(funcDecl.name ?: "")}($params)</code>")
            append(DocumentationMarkup.DEFINITION_END)
            if (comment.isNotEmpty()) {
                append(DocumentationMarkup.CONTENT_START)
                append("<p>${escapeHtml(comment).replace("\n", "<br/>")}</p>")
                append(DocumentationMarkup.CONTENT_END)
            }
            append(DocumentationMarkup.SECTIONS_START)
            append(DocumentationMarkup.SECTION_HEADER_START)
            append("Defined in:")
            append(DocumentationMarkup.SECTION_SEPARATOR)
            append("<p>${escapeHtml(funcDecl.containingFile.name)}</p>")
            append(DocumentationMarkup.SECTION_END)
            append(DocumentationMarkup.SECTIONS_END)
        }
    }

    private fun renderLetVariableDoc(letAssign: JsltLetAssignment): String {
        val exprPreview = letAssign.expr?.text?.take(120) ?: ""
        val comment = extractPrecedingComments(letAssign)
        return buildString {
            append(DocumentationMarkup.DEFINITION_START)
            append("<code>let ${escapeHtml(letAssign.name ?: "")} = ${escapeHtml(exprPreview)}</code>")
            append(DocumentationMarkup.DEFINITION_END)
            if (comment.isNotEmpty()) {
                append(DocumentationMarkup.CONTENT_START)
                append("<p>${escapeHtml(comment).replace("\n", "<br/>")}</p>")
                append(DocumentationMarkup.CONTENT_END)
            }
        }
    }

    private fun extractPrecedingComments(element: PsiElement): String {
        val lines = mutableListOf<String>()
        var prev = element.prevSibling
        while (prev is PsiComment || prev is PsiWhiteSpace) {
            if (prev is PsiComment) {
                lines.add(prev.text.removePrefix("//").trim())
            }
            prev = prev.prevSibling
        }
        return lines.reversed().joinToString("\n")
    }

    private fun escapeHtml(text: String): String =
        HtmlChunk.text(text).toString()
}
