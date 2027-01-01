package com.devarena.clienttask;

import java.util.List;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface DeliveryMapper {

    record Stored(long projectId, long taskId, int attempt, String runId, DeliveryReceipt.Status status, String receipt) {
    }

    String SELECT = "SELECT project_id, task_id, attempt, run_id, status, receipt FROM client_delivery ";
    String TASK = "WHERE project_id = #{projectId} AND task_id = #{taskId} ";

    @Select(SELECT + TASK + "ORDER BY attempt DESC LIMIT 1")
    Stored latest(long projectId, long taskId);

    @Select(SELECT + TASK + "AND attempt = #{attempt}")
    Stored find(long projectId, long taskId, int attempt);

    @Select(SELECT + TASK + "AND attempt < #{before} ORDER BY attempt DESC LIMIT #{limit}")
    List<Stored> history(long projectId, long taskId, int before, int limit);

    @Select(SELECT + TASK + "AND attempt > #{after} AND attempt < #{last} ORDER BY attempt LIMIT 32")
    List<Stored> earlier(long projectId, long taskId, int after, int last);

    @Select(SELECT + "WHERE status = 'REVIEWING'")
    List<Stored> incomplete();

    @Insert("""
            INSERT INTO client_delivery (project_id, task_id, attempt, run_id, status, receipt)
            VALUES (#{item.projectId}, #{item.taskId}, #{item.attempt}, #{item.runId}, 'REVIEWING', #{json})
            """)
    void begin(DeliveryReceipt item, String json);

    @Update("""
            UPDATE client_delivery SET status = #{item.status}, receipt = #{json}
             WHERE project_id = #{item.projectId} AND task_id = #{item.taskId} AND attempt = #{item.attempt}
               AND run_id = #{item.runId} AND status = 'REVIEWING'
            """)
    int complete(DeliveryReceipt item, String json);
}
