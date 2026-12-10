-- com.omni.framework.z.db 默认建表脚本
-- 启动时由 ZdbRuntime 执行；表已存在则跳过。
-- 逻辑表 = group + "__" + table，主键固定为 id 字段（VARCHAR）。
-- payload 列存放整行 JSON（含嵌套结构），保证与 JsonTableStore 数据无损互转。

CREATE TABLE database__datasource_config (id VARCHAR(256) PRIMARY KEY, payload VARCHAR(4000000));
CREATE TABLE database__driver_jar (id VARCHAR(256) PRIMARY KEY, payload VARCHAR(4000000));
CREATE TABLE database__driver_class_override (id VARCHAR(256) PRIMARY KEY, payload VARCHAR(4000000));
CREATE TABLE database__web_analysis_task (id VARCHAR(256) PRIMARY KEY, payload VARCHAR(4000000));
CREATE TABLE database__page_analysis_task (id VARCHAR(256) PRIMARY KEY, payload VARCHAR(4000000));
CREATE TABLE database__connector_page_catalog (id VARCHAR(256) PRIMARY KEY, payload VARCHAR(4000000));
CREATE TABLE database__render_engine_config (id VARCHAR(256) PRIMARY KEY, payload VARCHAR(4000000));
CREATE TABLE database__render_scene (id VARCHAR(256) PRIMARY KEY, payload VARCHAR(4000000));
CREATE TABLE user__user (id VARCHAR(256) PRIMARY KEY, payload VARCHAR(4000000));
CREATE TABLE transfer__configs (id VARCHAR(256) PRIMARY KEY, payload VARCHAR(4000000));
CREATE TABLE transfer__connectors (id VARCHAR(256) PRIMARY KEY, payload VARCHAR(4000000));
CREATE TABLE transfer__tasks (id VARCHAR(256) PRIMARY KEY, payload VARCHAR(4000000));
CREATE TABLE transfer__jobs (id VARCHAR(256) PRIMARY KEY, payload VARCHAR(4000000));
CREATE TABLE transfer__executions (id VARCHAR(256) PRIMARY KEY, payload VARCHAR(4000000));
CREATE TABLE discover__connectors (id VARCHAR(256) PRIMARY KEY, payload VARCHAR(4000000));
