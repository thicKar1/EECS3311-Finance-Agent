import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.List;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.context.Scope;

public class FinanceAgent {
    private LLMClient llm;
    private Map<String, String> availableTools;

    public FinanceAgent() {
        this.llm = new LLMClient();
        this.availableTools = new LinkedHashMap<>();

        String[] toolNames = {
            "budget", "transaction", "summary", "anomaly", "goal",
            "tax", "debt", "currency", "investment", "bill"
        };

        for (String name : toolNames) {
            FinanceTool tool = ToolFactory.createTool(name);
            if (tool != null) {
                availableTools.put(name, tool.getDescription());
            }
        }
    }

    public String processQuery(String userId, String query) {
        return processQuery(userId, query, "", null);
    }

    public String processQuery(String userId, String query, String conversationHistory, EvalTrace trace) {
        if (query == null || query.trim().isEmpty()) {
            return "Please enter a valid financial question or command.";
        }

        // Step 1: Reason (LLM selects tool and extracts parameters as tool|arg1|arg2)
        System.err.println("\n[Agent] Thinking about current query");
        Span invocation = trace == null ? null : trace.tracer().spanBuilder("invoke_agent finance").startSpan();
        Scope scope = invocation == null ? null : invocation.makeCurrent();
        if (invocation != null) invocation.setAttribute("gen_ai.operation.name", "invoke_agent");
        String decision;
        try {
        decision = llm.analyzeQueryForTool(query, availableTools, conversationHistory, trace);

        String contextData;

        // Step 2: Act (Execute the selected tool with extracted arguments)
        if (decision != null && !decision.trim().isEmpty()) {
            String[] parts = decision.split("\\|");
            String selectedToolName = parts[0].trim().toLowerCase();
            String[] toolArgs = (parts.length > 1)
                ? Arrays.copyOfRange(parts, 1, parts.length)
                : new String[]{};

            System.err.println("[Agent] Action Selected: " + selectedToolName + " | Args: " + Arrays.toString(toolArgs));
            Span toolSpan = trace == null ? null : trace.tracer().spanBuilder("execute_tool " + selectedToolName).startSpan();
            if (toolSpan != null) { toolSpan.setAttribute("gen_ai.operation.name", "execute_tool"); toolSpan.setAttribute("gen_ai.tool.name", selectedToolName); toolSpan.setAttribute("gen_ai.tool.call.arguments", Arrays.toString(toolArgs)); }
            try {
                FinanceTool tool = ToolFactory.createTool(selectedToolName);
                contextData = tool.execute(userId, toolArgs);
                System.err.println("[Agent] Tool completed");
                if (toolSpan != null) { toolSpan.setAttribute("gen_ai.tool.call.result", contextData); toolSpan.setStatus(StatusCode.OK); }
            } catch (Exception e) {
                contextData = "Error executing tool: " + e.getMessage();
                if (toolSpan != null) toolSpan.setStatus(StatusCode.ERROR);
            } finally { if (toolSpan != null) toolSpan.end(); }
        } else {
            System.err.println("[Agent] No specific tool required.");
            contextData = "No external data fetched.";
        }

        // Step 3: Synthesize (Final LLM response strictly grounded in retrieved tool data)
        System.err.println("[Agent] Generating final natural language response...");
        String answer = llm.generateFinalResponse(query, contextData, conversationHistory, trace);
        if (invocation != null) invocation.setStatus(StatusCode.OK);
        return answer;
        } catch (RuntimeException e) {
            if (invocation != null) invocation.setStatus(StatusCode.ERROR);
            throw e;
        } finally {
            if (scope != null) scope.close();
            if (invocation != null) invocation.end();
        }
    }
}
