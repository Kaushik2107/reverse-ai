ALTER TABLE agent_plans ADD COLUMN execution_status varchar(20) NOT NULL DEFAULT 'NOT_EXECUTED';
CREATE TABLE agent_tasks (
 tenant_id uuid NOT NULL,
 plan_id uuid NOT NULL,
 task_id varchar(64) NOT NULL,
 status varchar(20) NOT NULL,
 result jsonb NOT NULL,
 PRIMARY KEY(tenant_id,plan_id,task_id),
 FOREIGN KEY(tenant_id,plan_id) REFERENCES agent_plans(tenant_id,id)
);
