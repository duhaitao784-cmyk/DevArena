package com.devarena.clienttask;

import java.time.Instant;
import java.util.List;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface RegressionBatchMapper {

    record Stored(long projectId, String batchId, int attempt, RegressionBatch.Status status,
                  String plan, Instant completedAt, String reason) {
    }

    String SELECT = "SELECT project_id, batch_id, attempt, status, plan, completed_at, reason FROM regression_batch ";

    @Select(SELECT + "WHERE project_id = #{projectId} AND batch_id = #{batchId}")
    Stored find(long projectId, String batchId);

    @Select(SELECT + "WHERE project_id = #{projectId} AND attempt < #{before} ORDER BY attempt DESC LIMIT #{limit}")
    List<Stored> history(long projectId, int before, int limit);

    @Select("SELECT batch_id FROM regression_batch WHERE project_id = #{projectId} AND status = 'RUNNING' LIMIT 1")
    String active(long projectId);

    @Select("SELECT COALESCE(MAX(attempt), 0) + 1 FROM regression_batch WHERE project_id = #{projectId}")
    int next(long projectId);

    record Prior(String batchId, int attempt, String runId) {
    }

    @Select("""
            SELECT b.batch_id, b.attempt, r.run_id FROM regression_run r
              JOIN regression_batch b ON b.project_id = r.project_id AND b.attempt = r.batch_attempt
             WHERE r.project_id = #{projectId} AND r.task_id = #{taskId} AND r.check_id = #{check}
               AND b.status <> 'RUNNING' ORDER BY r.attempt DESC LIMIT 1
            """)
    Prior previous(long projectId, long taskId, String check);

    @Insert("""
            INSERT INTO regression_batch (project_id, batch_id, attempt, status, plan)
            VALUES (#{plan.projectId}, #{plan.batchId}, #{plan.attempt}, 'RUNNING', #{json})
            """)
    void begin(RegressionBatch.Plan plan, String json);

    @Update("""
            UPDATE regression_batch SET status = #{status}, completed_at = #{completedAt}, reason = #{reason}
             WHERE project_id = #{projectId} AND batch_id = #{batchId}
               AND attempt = #{attempt} AND status = 'RUNNING'
            """)
    int finish(RegressionBatch item);

    @Update("""
            UPDATE regression_batch SET status = 'PAUSED', completed_at = CURRENT_TIMESTAMP(3),
                reason = '后端重启，批量复测已暂停。请核实上次试订与清理记录，剩余题目未自动执行。'
             WHERE status = 'RUNNING'
            """)
    void pauseIncomplete();
}
