package com.devarena.clienttask;

import java.util.List;

import com.devarena.common.exception.ApiException;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Profile;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

@Service
@Profile("mysql")
public class DeliveryHistory {

    private final DeliveryMapper records;
    private final ObjectMapper json;

    public DeliveryHistory(DeliveryMapper records, ObjectMapper json) {
        this.records = records;
        this.json = json;
    }

    void begin(DeliveryReceipt item) {
        records.begin(item, json.writeValueAsString(item));
    }

    void complete(DeliveryReceipt item) {
        if (records.complete(item, json.writeValueAsString(item)) != 1) {
            throw new ApiException(HttpStatus.CONFLICT, "DELIVERY_CHANGED", "交付记录已更新，请刷新来信");
        }
    }

    /** DevArena 在本机单实例运行。上次进程在写请求后中断时只标记待核实，绝不重新下单。 */
    @EventListener(ApplicationReadyEvent.class)
    public void recover() {
        for (var pending : records.incomplete()) {
            complete(read(pending).blocked(DeliveryFeedback.interrupted()));
        }
    }

    DeliveryReceipt latest(long projectId, long taskId) {
        var row = records.latest(projectId, taskId);
        return row == null ? null : read(row);
    }

    List<DeliveryReceipt> history(long projectId, long taskId, int before, int limit) {
        return records.history(projectId, taskId, before, limit).stream().map(this::read).toList();
    }

    private DeliveryReceipt read(DeliveryMapper.Stored row) {
        try {
            var item = json.readValue(row.receipt(), DeliveryReceipt.class);
            if (item != null && item.projectId() == row.projectId() && item.taskId() == row.taskId()
                    && item.attempt() == row.attempt() && item.status() == row.status() && row.runId().equals(item.runId())
                    && item.consistent()) {
                return item;
            }
        } catch (JacksonException ex) {
            // 不回显损坏的 JSON。
        }
        throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "DELIVERY_RECEIPT_INVALID", "交付回执不完整或无法读取");
    }
}
