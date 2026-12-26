-- V0.4.3 的执行没有预算，历史数据保留 NULL。
ALTER TABLE agent_execution
    ADD COLUMN budget JSON NULL COMMENT '执行开始时生效的次数、Token 和时限配置';
