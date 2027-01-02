package com.devarena.clienttask;

import java.util.List;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface RegressionMapper {

    record Stored(long projectId, long taskId, String checkId, int attempt, int failedAttempt,
                  String runId, RegressionRun.Status status, String receipt) {
    }

    String SELECT = "SELECT project_id, task_id, check_id, attempt, failed_attempt, run_id, status, receipt FROM regression_run ";
    String ITEM = "WHERE project_id = #{projectId} AND task_id = #{taskId} AND check_id = #{check} ";

    @Select(SELECT + "WHERE project_id = #{projectId} AND run_id = #{runId}")
    Stored find(long projectId, String runId);

    @Select(SELECT + ITEM + "ORDER BY attempt DESC LIMIT 1")
    Stored latest(long projectId, long taskId, String check);

    @Select(SELECT + ITEM + "AND attempt < #{before} ORDER BY attempt DESC LIMIT #{limit}")
    List<Stored> history(long projectId, long taskId, String check, int before, int limit);

    @Select(SELECT + "WHERE status = 'RUNNING'")
    List<Stored> incomplete();

    @Insert("""
            INSERT INTO regression_run (project_id, task_id, check_id, attempt, failed_attempt, run_id, status, receipt)
            VALUES (#{run.projectId}, #{run.taskId}, #{run.check}, #{run.attempt}, #{run.failedAttempt},
                    #{run.runId}, 'RUNNING', #{json})
            """)
    void begin(RegressionRun run, String json);

    @Update("""
            UPDATE regression_run SET status = #{run.status}, receipt = #{json}
             WHERE project_id = #{run.projectId} AND task_id = #{run.taskId} AND check_id = #{run.check}
               AND attempt = #{run.attempt} AND run_id = #{run.runId} AND status = 'RUNNING'
            """)
    int finish(RegressionRun run, String json);
}
