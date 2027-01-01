package com.devarena.clienttask;

import java.util.List;
import java.util.function.Consumer;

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

    DeliveryReceipt find(long projectId, long taskId, int attempt) {
        var row = records.find(projectId, taskId, attempt);
        if (row == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "DELIVERY_NOT_FOUND", "当前来信没有这次交付");
        }
        return read(row);
    }

    List<DeliveryReceipt> history(long projectId, long taskId, int before, int limit) {
        return records.history(projectId, taskId, before, limit).stream().map(this::read).toList();
    }

    /** 复盘复用进度查询的末次回执。按顺序分批读取，不把全量试订明细写入评审快照。 */
    void replay(ClientTask task, Consumer<DeliveryReceipt> accept) {
        var last = task.lastDelivery();
        if (last == null) {
            return;
        }
        int after = 0;
        while (after < last.attempt() - 1) {
            var rows = records.earlier(task.projectId(), task.id(), after, last.attempt());
            if (rows.isEmpty()) {
                throw invalid();
            }
            for (var row : rows) {
                if (row.attempt() != after + 1) {
                    throw invalid();
                }
                accept.accept(read(row));
                after = row.attempt();
            }
        }
        accept.accept(last);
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
        throw invalid();
    }

    static ApiException invalid() {
        return new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "DELIVERY_RECEIPT_INVALID", "交付回执不完整或无法读取");
    }
}
