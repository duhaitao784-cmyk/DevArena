package com.devarena.execution.mapper;

import java.util.List;

import com.devarena.execution.model.ExecutionDetail.Info;
import com.devarena.execution.model.ExecutionFilter;
import com.devarena.execution.model.ExecutionSummary;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface ExecutionMapper {

    String COLUMNS = """
            SELECT e.execution_id, e.project_id, c.session_id, e.operation, e.status, e.error_code, e.started_at,
                   e.duration_ms, e.model_calls, e.tool_calls, e.reported_calls,
                   e.input_tokens, e.output_tokens, e.total_tokens
            """;

    String SCOPE = """
            FROM agent_execution e
            LEFT JOIN conversation c ON c.id = e.conversation_id AND c.project_id = e.project_id
            WHERE e.project_id = #{projectId}
            """;

    String FILTERS = """
            <if test="filter.operation != null">AND e.operation = #{filter.operation}</if>
            <if test="filter.status != null">AND e.status = #{filter.status}</if>
            <if test="filter.sessionId != null">AND c.session_id = #{filter.sessionId}</if>
            """;

    @Insert("""
            INSERT INTO agent_execution (execution_id, project_id, conversation_id, operation, status, error_code,
                    started_at, duration_ms, model_calls, tool_calls, reported_calls,
                    input_tokens, output_tokens, total_tokens, steps, budget)
            VALUES (#{info.executionId}, #{info.projectId}, #{conversationId}, #{info.operation}, #{info.status},
                    #{info.errorCode}, #{info.startedAt}, #{info.durationMs}, #{info.modelCalls}, #{info.toolCalls},
                    #{info.reportedCalls}, #{info.inputTokens}, #{info.outputTokens}, #{info.totalTokens}, #{steps},
                    #{budget})
            """)
    void insert(Info info, Long conversationId, String steps, String budget);

    @Select("<script>" + COLUMNS + SCOPE + FILTERS + "ORDER BY e.id DESC LIMIT #{limit} OFFSET #{offset}</script>")
    List<Info> list(long projectId, ExecutionFilter filter, int offset, int limit);

    @Select(COLUMNS + SCOPE + "AND e.execution_id = #{executionId}")
    Info find(long projectId, String executionId);

    record Payload(String steps, String budget) {
    }

    @Select("SELECT steps, budget FROM agent_execution WHERE project_id = #{projectId} AND execution_id = #{executionId}")
    Payload payload(long projectId, String executionId);

    @Select("""
            <script>
            SELECT COUNT(*) AS execution_count,
                   COUNT(CASE WHEN e.status = 'SUCCEEDED' THEN 1 END) AS succeeded_count,
                   COUNT(CASE WHEN e.status = 'FAILED' THEN 1 END) AS failed_count,
                   COUNT(CASE WHEN e.status = 'PARTIAL' THEN 1 END) AS partial_count,
                   COUNT(CASE WHEN e.status = 'SKIPPED' THEN 1 END) AS skipped_count,
                   COUNT(CASE WHEN e.status = 'CANCELLED' THEN 1 END) AS cancelled_count,
                   COALESCE(SUM(e.duration_ms), 0) AS duration_ms, COALESCE(SUM(e.model_calls), 0) AS model_calls,
                   COALESCE(SUM(e.tool_calls), 0) AS tool_calls, COALESCE(SUM(e.reported_calls), 0) AS reported_calls,
                   SUM(e.input_tokens) AS input_tokens, SUM(e.output_tokens) AS output_tokens,
                   SUM(e.total_tokens) AS total_tokens
            """ + SCOPE + FILTERS + "</script>")
    ExecutionSummary summary(long projectId, ExecutionFilter filter);
}
