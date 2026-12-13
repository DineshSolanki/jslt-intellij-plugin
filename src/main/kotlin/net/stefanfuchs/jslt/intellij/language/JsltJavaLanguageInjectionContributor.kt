package net.stefanfuchs.jslt.intellij.language

import com.intellij.lang.injection.MultiHostInjector
import com.intellij.lang.injection.MultiHostRegistrar
import com.intellij.psi.ElementManipulators
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiLanguageInjectionHost
import com.intellij.psi.PsiLiteralExpression

/**
 * Injects JSLT language support into Java string literals and text blocks
 * whose content starts with `// JSLT`.
 */
class JsltJavaLanguageInjectionContributor : MultiHostInjector {

    override fun getLanguagesToInject(registrar: MultiHostRegistrar, context: PsiElement) {
        if (context !is PsiLiteralExpression) return
        val host = context as? PsiLanguageInjectionHost ?: return
        val value = context.value as? String ?: return
        if (!value.trimStart().startsWith("// JSLT")) return

        val range = ElementManipulators.getValueTextRange(host)
        if (range.isEmpty) return

        registrar.startInjecting(JsltLanguage)
            .addPlace(null, null, host, range)
            .doneInjecting()
    }

    override fun elementsToInjectIn(): List<Class<out PsiElement>> =
        listOf(PsiLiteralExpression::class.java)
}
