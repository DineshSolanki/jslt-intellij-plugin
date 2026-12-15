import com.schibsted.spt.data.jslt.Parser;
import com.schibsted.spt.data.jslt.ResourceResolver;
import com.schibsted.spt.data.jslt.impl.ExperimentalModule;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

/**
 * Dual-mode runner for official Schibsted JSLT 0.2.0:
 * - `--server`: Persistent stdio JSON-line worker for ~2-5ms Live Preview updates.
 * - CLI args: `<jsltFile> <inputJsonFile> <extVarsJsonFile> <experimental> <baseDir>`
 */
public class JsltCliRunner {
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    public static void main(String[] args) throws Exception {
        if (args.length > 0 && "--server".equals(args[0])) {
            runServer();
            return;
        }
        if (args.length < 5) {
            System.err.println("Usage: JsltCliRunner --server | <jsltFile> <inputJsonFile> <extVarsJsonFile> <experimental> <baseDir>");
            System.exit(2);
        }

        String jslt = stripBom(Files.readString(Path.of(args[0]), StandardCharsets.UTF_8));
        String inputJson = stripBom(Files.readString(Path.of(args[1]), StandardCharsets.UTF_8));
        String extVarsJson = stripBom(Files.readString(Path.of(args[2]), StandardCharsets.UTF_8));
        boolean experimental = Boolean.parseBoolean(args[3]);
        String baseDir = args[4];
        String sourceName = Path.of(args[0]).getFileName().toString();

        System.out.print(execute(jslt, inputJson, extVarsJson, experimental, baseDir, sourceName));
    }

    private static void runServer() throws Exception {
        BufferedReader reader = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
        PrintWriter writer = new PrintWriter(System.out, true, StandardCharsets.UTF_8);

        String line;
        while ((line = reader.readLine()) != null) {
            if (line.isBlank()) continue;
            long id = 0;
            long start = System.nanoTime();
            try {
                JsonNode req = MAPPER.readTree(line);
                id = req.has("id") ? req.get("id").asLong() : 0;
                String jslt = stripBom(req.has("jslt") ? req.get("jslt").asString() : "");
                String inputJson = stripBom(req.has("inputJson") ? req.get("inputJson").asString() : "{}");
                String extVarsJson = stripBom(req.has("extVarsJson") ? req.get("extVarsJson").asString() : "{}");
                boolean experimental = req.has("experimental") && req.get("experimental").asBoolean();
                String baseDir = req.has("baseDir") ? req.get("baseDir").asString() : ".";
                String sourceName = req.has("sourceName") ? req.get("sourceName").asString() : "<preview>";

                String formatted = execute(jslt, inputJson, extVarsJson, experimental, baseDir, sourceName);
                long elapsedMs = Math.max(1, (System.nanoTime() - start) / 1_000_000L);
                Map<String, Object> resp = new HashMap<>();
                resp.put("id", id);
                resp.put("ok", true);
                resp.put("formattedJson", formatted);
                resp.put("elapsedMs", elapsedMs);
                writer.println(MAPPER.writeValueAsString(resp));
            } catch (Exception e) {
                Map<String, Object> resp = new HashMap<>();
                resp.put("id", id);
                resp.put("ok", false);
                resp.put("message", e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName());
                writer.println(MAPPER.writeValueAsString(resp));
            }
            writer.flush();
        }
    }

    private static String execute(
            String jslt,
            String inputJson,
            String extVarsJson,
            boolean experimental,
            String baseDir,
            String sourceName
    ) throws Exception {
        Parser parser = new Parser(new StringReader(jslt))
                .withSource(sourceName)
                .withResourceResolver((ResourceResolver) resourcePath -> {
                    String cp = resourcePath.startsWith("classpath:")
                            ? resourcePath.substring("classpath:".length()).replaceFirst("^/+", "")
                            : resourcePath;
                    File f = new File(baseDir, cp);
                    if (f.isFile()) {
                        try {
                            return new FileReader(f, StandardCharsets.UTF_8);
                        } catch (java.io.IOException e) {
                            throw new UncheckedIOException(e);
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
        JsonNode inputNode = MAPPER.readTree(inputJson.isBlank() ? "{}" : inputJson);

        Map<String, JsonNode> vars = new HashMap<>();
        if (!extVarsJson.isBlank() && !extVarsJson.trim().equals("{}")) {
            JsonNode varsNode = MAPPER.readTree(extVarsJson);
            if (!varsNode.isObject()) {
                throw new IllegalArgumentException("External variables must be a JSON object");
            }
            for (String key : varsNode.propertyNames()) {
                vars.put(key, varsNode.get(key));
            }
        }

        JsonNode result = vars.isEmpty() ? expr.apply(inputNode) : expr.apply(vars, inputNode);
        return MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(result);
    }

    private static String stripBom(String s) {
        return (s != null && !s.isEmpty() && s.charAt(0) == '\uFEFF') ? s.substring(1) : s;
    }
}
