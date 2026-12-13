package net.stefanfuchs.jslt.intellij.language.execution

import com.intellij.testFramework.fixtures.BasePlatformTestCase

class JsltRunnerTest : BasePlatformTestCase() {

    fun testBasicTransformation() {
        val result = JsltRunner.execute(
            jsltText = """{"greeting": "Hello, " + .name}""",
            jsonText = """{"name": "JSLT"}"""
        )
        assertTrue(result is JsltRunner.ExecutionResult.Success)
        val success = result as JsltRunner.ExecutionResult.Success
        assertTrue(success.formattedJson.contains("Hello, JSLT"))
    }

    fun testRelativeImportResolution() {
        val lib = myFixture.addFileToProject(
            "lib/helpers.jslt",
            """
            def shout(s)
              uppercase(${'$'}s) + "!"
            """.trimIndent()
        )
        assertNotNull(lib)
        val mainFile = myFixture.addFileToProject(
            "main.jslt",
            """
            import "lib/helpers.jslt" as h
            {"msg": h:shout(.name)}
            """.trimIndent()
        )
        val result = JsltRunner.execute(
            jsltText = mainFile.text,
            jsonText = """{"name": "world"}""",
            jsltFile = mainFile.virtualFile
        )
        assertTrue(result is JsltRunner.ExecutionResult.Success)
        val success = result as JsltRunner.ExecutionResult.Success
        assertTrue(success.formattedJson.contains("WORLD!"))
    }

    fun testInvalidJsltReturnsFailure() {
        val result = JsltRunner.execute(
            jsltText = "if (.a",
            jsonText = "{}"
        )
        assertTrue(result is JsltRunner.ExecutionResult.Failure)
    }

    fun testUnicodeIdentifiersInJslt020() {
        val result = JsltRunner.execute(
            jsltText = """let café = 0.25
                |{"pos": ${'$'}café, "neg": -0.25}""".trimMargin(),
            jsonText = "{}"
        )
        assertTrue(result.toString(), result is JsltRunner.ExecutionResult.Success)
        val json = (result as JsltRunner.ExecutionResult.Success).formattedJson
        assertTrue("Expected 0.25 in: $json", json.contains("0.25"))
        assertTrue("Expected -0.25 in: $json", json.contains("-0.25"))
    }

    fun testExternalVariablesAndExperimentalGroupBy() {
        val result = JsltRunner.execute(
            jsltText = """
                import "http://jslt.schibsted.com/2018/experimental" as exp
                {
                  "tenant": ${'$'}headers.tenant,
                  "grouped": exp:group-by(.items, .type, .name)
                }
            """.trimIndent(),
            jsonText = """{"items": [{"type": "a", "name": "one"}, {"type": "a", "name": "two"}]}""",
            externalVarsJson = """{"headers": {"tenant": "acme"}}""",
            enableExperimental = true,
            project = project
        )
        assertTrue(result.toString(), result is JsltRunner.ExecutionResult.Success)
        val json = (result as JsltRunner.ExecutionResult.Success).formattedJson
        assertTrue(json.contains("acme"))
        assertTrue(json.contains("one"))
    }

    fun testClasspathImportResolution() {
        myFixture.addFileToProject(
            "transforms/common.jslt",
            """
            def wrap(v)
              "[" + ${'$'}v + "]"
            """.trimIndent()
        )
        val result = JsltRunner.execute(
            jsltText = """
                import "classpath:transforms/common.jslt" as c
                {"out": c:wrap(.x)}
            """.trimIndent(),
            jsonText = """{"x": "ok"}""",
            project = project
        )
        assertTrue(result.toString(), result is JsltRunner.ExecutionResult.Success)
        val json = (result as JsltRunner.ExecutionResult.Success).formattedJson
        assertTrue(json.contains("[ok]"))
    }

    fun testJsonKeysAtPath() {
        val jsonFile = myFixture.addFileToProject(
            "sample.json",
            """{"user": {"firstName": "Ada", "lastName": "Lovelace"}, "active": true}"""
        )
        val rootKeys = JsltRunner.getJsonKeysAtPath(jsonFile.virtualFile, emptyList())
        assertContainsElements(rootKeys, "user", "active")

        val nestedKeys = JsltRunner.getJsonKeysAtPath(jsonFile.virtualFile, listOf("user"))
        assertContainsElements(nestedKeys, "firstName", "lastName")
    }
}
