import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.json.JSONObject;

/** KUMA JSON-Lines adapter; one isolated agent and financial identity per Case. */
final class FinanceEvalSession {
    static void run() throws Exception {
        PrintWriter protocolOut = new PrintWriter(System.out, true, StandardCharsets.UTF_8);
        System.setOut(System.err);
        FinanceAgent agent = new FinanceAgent();
        String userId = "kuma-" + UUID.randomUUID();
        StringBuilder history = new StringBuilder();
        try (BufferedReader in = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8))) {
            String line;
            while ((line = in.readLine()) != null) {
                JSONObject request = new JSONObject(line);
                String id = request.getString("id");
                String query = request.getString("input");
                String answer;
                boolean exported = false;
                try (EvalTrace trace = EvalTrace.fromSettings(request.getJSONObject("otlp"))) {
                    answer = agent.processQuery(userId, query, history.toString(), trace);
                    try { trace.requireDelivered(); exported = true; }
                    catch (RuntimeException e) { System.err.println("Trace export incomplete: " + e.getMessage()); }
                }
                history.append("User: ").append(query).append("\nAssistant: ").append(answer).append("\n");
                protocolOut.println(new JSONObject().put("id", id).put("output", answer)
                    .put("telemetry_export_ok", exported));
                if (protocolOut.checkError()) throw new IllegalStateException("Response pipe closed");
            }
        }
    }
}
