package net.stefanfuchs.jslt.intellij.language

import com.intellij.codeInsight.completion.*
import com.intellij.codeInsight.lookup.LookupElement
import com.intellij.codeInsight.lookup.LookupElementBuilder
import com.intellij.icons.AllIcons
import com.intellij.patterns.PlatformPatterns
import com.intellij.psi.PsiElement
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.psi.util.childrenOfType
import com.intellij.psi.util.elementType
import com.intellij.util.ProcessingContext
import com.schibsted.spt.data.jslt.impl.BuiltinFunctions
import net.stefanfuchs.jslt.intellij.language.execution.JsltExecutionSettings
import net.stefanfuchs.jslt.intellij.language.execution.JsltRunner
import net.stefanfuchs.jslt.intellij.language.psi.*

class JsltCompletionContributor : CompletionContributor() {

    init {
        extend(
            CompletionType.BASIC,
            PlatformPatterns.psiElement().withLanguage(JsltLanguage),
            object : CompletionProvider<CompletionParameters>() {
                override fun addCompletions(
                    parameters: CompletionParameters,
                    context: ProcessingContext,
                    resultSet: CompletionResultSet
                ) {
                    val position = parameters.position
                    val parent = position.parent

                    // Do not complete inside strings, comments, or declaration names
                    if (position.elementType == JsltTypes.STRING ||
                        position.elementType == JsltTypes.COMMENT ||
                        parent is JsltLetVariableDecl ||
                        parent is JsltFunctionDeclNameDecl ||
                        parent is JsltFunctionDeclParamDecl
                    ) {
                        return
                    }

                    // 1. JSON path & external variable field completion after '.'
                    if (isDotContext(position)) {
                        addJsonPathCompletions(parameters, position, resultSet)
                        return
                    }

                    // 2. Imported function completion (e.g. alias:func)
                    addImportedFunctionCompletions(parameters, resultSet)

                    if (position.elementType == JsltTypes.IDENT) {
                        // 3. Language keywords
                        val keywords = listOf("false", "true", "null", "let", "if", "else", "for", "import", "def")
                        keywords.forEach { kw ->
                            resultSet.addElement(LookupElementBuilder.create(kw).bold())
                        }

                        // 4. Built-in functions with parentheses insert handler
                        val allBuiltinNames = (BuiltinFunctions.functions.keys +
                            JsltBuiltinFunctions.getAllFunctionNames()).toSet().sorted()

                        allBuiltinNames.forEach { funcName ->
                            val spec = JsltBuiltinFunctions.getSpec(funcName)
                            val desc = spec?.description ?: ""
                            val zeroArgs = spec?.hasZeroArgsOnly == true
                            resultSet.addElement(
                                LookupElementBuilder
                                    .create(funcName)
                                    .withIcon(AllIcons.Nodes.Function)
                                    .withTypeText("built-in", true)
                                    .appendTailText("()", true)
                                    .withTailText(if (desc.isNotEmpty()) " - $desc" else "", true)
                                    .withInsertHandler(functionInsertHandler(zeroArgs))
                            )
                        }

                        // 5. Custom Java functions from settings
                        JsltExecutionSettings.getInstance(parameters.originalFile.project)
                            .customFunctions
                            .forEach { customName ->
                                resultSet.addElement(
                                    LookupElementBuilder
                                        .create(customName)
                                        .withIcon(AllIcons.Nodes.Function)
                                        .withTypeText("custom", true)
                                        .appendTailText("()", true)
                                        .withInsertHandler(functionInsertHandler(false))
                                )
                            }

                        // 6. User-defined functions in current file
                        parameters.originalFile
                            .childrenOfType<JsltFunctionDecl>()
                            .forEach { funcDecl ->
                                val name = funcDecl.name ?: return@forEach
                                val paramCount = funcDecl.functionDeclParamList?.functionDeclParamDeclList?.size ?: 0
                                val paramText = if (paramCount == 0) "()" else "($paramCount param${if (paramCount > 1) "s" else ""})"
                                resultSet.addElement(
                                    LookupElementBuilder
                                        .create(name)
                                        .withIcon(AllIcons.Nodes.Method)
                                        .withTypeText(funcDecl.containingFile.name)
                                        .appendTailText(paramText, true)
                                        .withInsertHandler(functionInsertHandler(paramCount == 0))
                                )
                            }
                    }
                }
            }
        )
    }

    private fun isDotContext(position: PsiElement): Boolean {
        val prev = PsiTreeUtil.prevVisibleLeaf(position)
        if (position.elementType == JsltTypes.DOT) return true
        if (prev?.elementType == JsltTypes.DOT) return true
        if (position.parent is JsltDotKey) return true
        return false
    }

    private fun addJsonPathCompletions(
        parameters: CompletionParameters,
        position: PsiElement,
        resultSet: CompletionResultSet
    ) {
        val originalFile = parameters.originalFile.virtualFile ?: return
        val project = parameters.originalFile.project

        val chainable = PsiTreeUtil.getParentOfType(position, JsltChainable::class.java)
        val localSegments = extractChainablePath(chainable, dropLast = true)

        // Check if chainable starts with `$var` (either external variable or `let` alias)
        val varUsage = chainable?.variableUsage
        if (varUsage != null) {
            val varName = varUsage.name ?: return
            val resolved = varUsage.reference.resolve()
            if (resolved == null) {
                val extSuggestions = JsltRunner.getExternalVarSuggestions(project, originalFile, varName, localSegments)
                addSuggestionElements(extSuggestions, resultSet)
                return
            } else if (resolved is JsltLetVariableDecl) {
                val letAssign = resolved.parent as? JsltLetAssignment
                val letChain = PsiTreeUtil.findChildOfType(letAssign?.expr, JsltChainable::class.java, false)
                if (letChain != null && letAssign?.expr?.text?.trim() == letChain.text.trim()) {
                    val baseSegments = extractChainablePath(letChain, dropLast = false)
                    val suggestions = JsltRunner.getJsonSuggestions(project, originalFile, baseSegments + localSegments)
                    addSuggestionElements(suggestions, resultSet)
                    return
                }
            }
        }

        // Prepend enclosing `for (...)` and pipe `|` context paths
        val contextPrefix = extractEnclosingContextPath(position)
        val suggestions = JsltRunner.getJsonSuggestions(project, originalFile, contextPrefix + localSegments)
        addSuggestionElements(suggestions, resultSet)
    }

    private fun addSuggestionElements(
        suggestions: List<JsltRunner.JsonFieldSuggestion>,
        resultSet: CompletionResultSet
    ) {
        suggestions.forEach { field ->
            var builder = LookupElementBuilder
                .create(field.name)
                .withIcon(AllIcons.Nodes.Property)
                .withTypeText(field.typeText, true)
            if (field.samplePreview != null) {
                builder = builder.withTailText("  ${field.samplePreview}", true)
            }
            resultSet.addElement(builder)
        }
    }

    private fun extractEnclosingContextPath(position: PsiElement): List<String> {
        val prefixSegments = mutableListOf<String>()
        var current: PsiElement? = position.parent
        while (current != null) {
            when (current) {
                is JsltArrayFor -> {
                    val body = current.arrayForBody
                    if (body != null && PsiTreeUtil.isAncestor(body, position, false)) {
                        val loopExpr = current.parenthesisExpr?.expr
                        val loopChain = PsiTreeUtil.findChildOfType(loopExpr, JsltChainable::class.java, false)
                        if (loopChain != null && loopExpr?.text?.trim() == loopChain.text.trim()) {
                            prefixSegments.addAll(0, extractChainablePath(loopChain, dropLast = false))
                        }
                    }
                }
                is JsltObjectComprehensionBody -> {
                    val body = current.objectComprehensionForBody
                    if (body != null && PsiTreeUtil.isAncestor(body, position, false)) {
                        val loopExpr = current.parenthesisExpr?.expr
                        val loopChain = PsiTreeUtil.findChildOfType(loopExpr, JsltChainable::class.java, false)
                        if (loopChain != null && loopExpr?.text?.trim() == loopChain.text.trim()) {
                            prefixSegments.addAll(0, extractChainablePath(loopChain, dropLast = false))
                        }
                    }
                }
                is JsltExpr -> {
                    val pipes = current.pipeOperatorList
                    val operands = current.orExprList
                    if (pipes.isNotEmpty() && operands.size > 1) {
                        for (i in pipes.indices) {
                            if (pipes[i].textRange.endOffset <= position.textRange.startOffset) {
                                val leftOperand = operands[i]
                                val leftChain = PsiTreeUtil.findChildOfType(leftOperand, JsltChainable::class.java, false)
                                if (leftChain != null && leftOperand.text.trim() == leftChain.text.trim()) {
                                    prefixSegments.addAll(0, extractChainablePath(leftChain, dropLast = false))
                                }
                            }
                        }
                    }
                }
            }
            current = current.parent
        }
        return prefixSegments
    }

    private fun extractChainablePath(chainable: JsltChainable?, dropLast: Boolean): List<String> {
        if (chainable == null) return emptyList()
        val text = chainable.text
        val rawParts = text.split(".").drop(1)
        val parts = if (dropLast && rawParts.isNotEmpty()) rawParts.dropLast(1) else rawParts
        val segments = mutableListOf<String>()
        for (part in parts) {
            val clean = part.substringBefore("[").trim().removeSurrounding("\"")
            if (clean.isNotEmpty() && !clean.contains("IntellijIdeaRulezzz")) {
                segments.add(clean)
            }
        }
        return segments
    }

    private fun addImportedFunctionCompletions(
        parameters: CompletionParameters,
        resultSet: CompletionResultSet
    ) {
        val importDeclarations = parameters.originalFile
            .childrenOfType<JsltImportDeclarations>()
            .firstOrNull()
            ?.importDeclarationList
            ?: return

        for (importDecl in importDeclarations) {
            val alias = importDecl.name ?: continue
            val importedFile = importDecl.reference.resolve() as? JsltFile ?: continue
            val exportedFuncs = importedFile.childrenOfType<JsltFunctionDecl>()
            for (funcDecl in exportedFuncs) {
                val funcName = funcDecl.name ?: continue
                val paramCount = funcDecl.functionDeclParamList?.functionDeclParamDeclList?.size ?: 0
                val qualified = "$alias:$funcName"
                val paramText = if (paramCount == 0) "()" else "($paramCount param${if (paramCount > 1) "s" else ""})"
                resultSet.addElement(
                    LookupElementBuilder
                        .create(qualified)
                        .withIcon(AllIcons.Nodes.Method)
                        .withTypeText(importedFile.name, true)
                        .appendTailText(paramText, true)
                        .withInsertHandler(functionInsertHandler(paramCount == 0))
                )
            }
        }
    }

    private fun functionInsertHandler(zeroArgs: Boolean): InsertHandler<LookupElement> {
        return InsertHandler { insertionContext, _ ->
            val editor = insertionContext.editor
            val document = editor.document
            val tailOffset = insertionContext.tailOffset
            val chars = document.charsSequence
            if (tailOffset < chars.length && chars[tailOffset] == '(') {
                editor.caretModel.moveToOffset(tailOffset + 1)
                return@InsertHandler
            }
            document.insertString(tailOffset, "()")
            editor.caretModel.moveToOffset(if (zeroArgs) tailOffset + 2 else tailOffset + 1)
        }
    }
}
