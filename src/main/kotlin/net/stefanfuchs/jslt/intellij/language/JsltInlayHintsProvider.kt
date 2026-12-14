package net.stefanfuchs.jslt.intellij.language

import com.intellij.codeInsight.hints.declarative.HintFormat
import com.intellij.codeInsight.hints.declarative.InlayHintsCollector
import com.intellij.codeInsight.hints.declarative.InlayHintsProvider
import com.intellij.codeInsight.hints.declarative.InlayTreeSink
import com.intellij.codeInsight.hints.declarative.InlineInlayPosition
import com.intellij.codeInsight.hints.declarative.SharedBypassCollector
import com.intellij.openapi.editor.Editor
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import net.stefanfuchs.jslt.intellij.language.psi.JsltFunctionCall
import net.stefanfuchs.jslt.intellij.language.psi.JsltFunctionDecl
import net.stefanfuchs.jslt.intellij.language.psi.JsltFunctionDeclNameDecl

/**
 * Displays parameter name inlay hints at JSLT function call sites using the declarative inlay API.
 */
class JsltInlayHintsProvider : InlayHintsProvider {

    override fun createCollector(file: PsiFile, editor: Editor): InlayHintsCollector {
        return object : SharedBypassCollector {
            override fun collectFromElement(element: PsiElement, sink: InlayTreeSink) {
                if (element !is JsltFunctionCall) return

                val args = element.exprList
                if (args.isEmpty()) return

                val paramNames = resolveParamNames(element) ?: return
                args.forEachIndexed { index, argExpr ->
                    val paramName = paramNames.getOrNull(index) ?: return@forEachIndexed
                    // Skip redundant hints when argument is already $paramName
                    if (argExpr.text == "$$paramName") return@forEachIndexed
                    sink.addPresentation(
                        InlineInlayPosition(argExpr.textRange.startOffset, relatedToPrevious = false),
                        hintFormat = HintFormat.default
                    ) {
                        text("$paramName:")
                    }
                }
            }
        }
    }

    private fun resolveParamNames(call: JsltFunctionCall): List<String>? {
        val funcName = call.functionName
        val resolved = funcName.reference.resolve()
        if (resolved is JsltFunctionDeclNameDecl) {
            val decl = resolved.parent as? JsltFunctionDecl ?: return null
            return decl.functionDeclParamList?.functionDeclParamDeclList?.mapNotNull { it.name }
        }
        val spec = JsltBuiltinFunctions.getSpec(funcName.name ?: "") ?: return null
        return spec.params.map { it.name }
    }
}
