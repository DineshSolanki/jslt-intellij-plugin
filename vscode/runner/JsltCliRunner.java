import com.schibsted.spt.data.jslt.Parser;
import com.schibsted.spt.data.jslt.ResourceResolver;
import com.schibsted.spt.data.jslt.impl.ExperimentalModule;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.File;
import java.io.FileReader;
import java.io.InputStreamReader;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

/**
 * Lightweight CLI bridge to execute official Schibsted JSLT 0.2.0 from VS Code.
 * Args: <jsltFile> <inputJsonFile> <extVarsJsonFile> <experimental:true|false> <baseDir>
 */
public class JsltCliRunner {
    public static void main(String[] args) throws Exception {
        if (args.length < 5) {
            System.err.println("Usage: JsltCliRunner <jsltFile> <inputJsonFile> <extVarsJsonFile> <experimental> <baseDir>");
            System.exit(2);
        }

        String jslt = stripBom(Files.readString(Path.of(args[0]), StandardCharsets.UTF_8));
        String inputJson = stripBom(Files.readString(Path.of(args[1]), StandardCharsets.UTF_8));
        String extVarsJson = stripBom(Files.readString(Path.of(args[2]), StandardCharsets.UTF_8));
        boolean experimental = Boolean.parseBoolean(args[3]);
        String baseDir = args[4];

        JsonMapper mapper = JsonMapper.builder().build();
        Parser parser = new Parser(new StringReader(jslt))
                .withSource(Path.of(args[0]).getFileName().toString())
                .withResourceResolver((ResourceResolver) resourcePath -> {
                    String cp = resourcePath.startsWith("classpath:")
                            ? resourcePath.substring("classpath:".length()).replaceFirst("^/+", "")
                            : resourcePath;
                    File f = new File(baseDir, cp);
                    if (f.isFile()) {
                        try {
                            return new FileReader(f, StandardCharsets.UTF_8);
                        } catch (java.io.IOException e) {
                            throw new java.io.UncheckedIOException(e);
                        }
                    }
                    var stream = JsltCliRunner.class.getClassLoader().getResourceAsStream(cp);
                    if (stream != null) {
                        return new InputStreamReader(stream, StandardCharsets.UTF_8);
                    }
                    throw new IllegalArgumentException("Cannot resolve JSLT import: " + resourcePath);
                });

        if (experimental) {
            Map<String, com.schibsted.spt.data.jslt.Module> mods = new HashMap<>();
            mods.put(ExperimentalModule.URI, new ExperimentalModule());
            parser = parser.withNamedModules(mods);
        }

        var expr = parser.compile();
        JsonNode inputNode = mapper.readTree(inputJson);

        Map<String, JsonNode> vars = new HashMap<>();
        if (!extVarsJson.isBlank() && !extVarsJson.trim().equals("{}")) {
            JsonNode varsNode = mapper.readTree(extVarsJson);
            if (!varsNode.isObject()) {
                throw new IllegalArgumentException("External variables must be a JSON object");
            }
            for (String key : varsNode.propertyNames()) {
                vars.put(key, varsNode.get(key));
            }
        }

        JsonNode result = vars.isEmpty() ? expr.apply(inputNode) : expr.apply(vars, inputNode);
        System.out.print(mapper.writerWithDefaultPrettyPrinter().writeValueAsString(result));
    }

    private static String stripBom(String s) {
        return (s != null && !s.isEmpty() && s.charAt(0) == '\uFEFF') ? s.substring(1) : s;
    }
}
