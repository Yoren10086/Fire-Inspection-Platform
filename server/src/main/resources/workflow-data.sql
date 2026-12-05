INSERT INTO nf_task(id,site_id,template_name,inspector_id,created_at,submitted_at)
SELECT 'JC-001','P-01','教学楼日常防火检查','U-02',TIMESTAMPADD(DAY,-2,CURRENT_TIMESTAMP),TIMESTAMPADD(DAY,-2,CURRENT_TIMESTAMP)
WHERE NOT EXISTS (SELECT id FROM nf_task WHERE id='JC-001');
INSERT INTO nf_task(id,site_id,template_name,inspector_id,created_at)
SELECT 'JC-002','P-02','商业楼宇营业前检查','U-02',TIMESTAMPADD(DAY,-1,CURRENT_TIMESTAMP)
WHERE NOT EXISTS (SELECT id FROM nf_task WHERE id='JC-002');
INSERT INTO nf_task(id,site_id,template_name,inspector_id,created_at)
SELECT 'JC-003','P-01','教学楼日常防火检查','U-02',TIMESTAMPADD(DAY,-1,CURRENT_TIMESTAMP)
WHERE NOT EXISTS (SELECT id FROM nf_task WHERE id='JC-003');

INSERT INTO nf_task_item(id,task_id,position,point_id,point_name,label,photo_required,result)
SELECT 'JC-001-1','JC-001',1,'D-01','一层东侧疏散通道','疏散通道保持畅通',FALSE,'异常'
WHERE NOT EXISTS (SELECT id FROM nf_task_item WHERE id='JC-001-1');
INSERT INTO nf_task_item(id,task_id,position,point_id,point_name,label,photo_required,result)
SELECT 'JC-001-2','JC-001',2,'D-02','二层东楼梯间','应急照明功能正常',TRUE,'异常'
WHERE NOT EXISTS (SELECT id FROM nf_task_item WHERE id='JC-001-2');
INSERT INTO nf_task_item(id,task_id,position,point_id,point_name,label,photo_required,result)
SELECT 'JC-001-3','JC-001',3,'D-03','一层西侧安全出口','安全出口可正常开启',FALSE,'正常'
WHERE NOT EXISTS (SELECT id FROM nf_task_item WHERE id='JC-001-3');
INSERT INTO nf_task_item(id,task_id,position,point_id,point_name,label,photo_required,result)
SELECT 'JC-002-1','JC-002',1,'D-04','北侧安全出口','安全出口畅通',TRUE,''
WHERE NOT EXISTS (SELECT id FROM nf_task_item WHERE id='JC-002-1');
INSERT INTO nf_task_item(id,task_id,position,point_id,point_name,label,photo_required,result)
SELECT 'JC-002-2','JC-002',2,'D-05','一层服务台','灭火器在位、压力正常',FALSE,''
WHERE NOT EXISTS (SELECT id FROM nf_task_item WHERE id='JC-002-2');
INSERT INTO nf_task_item(id,task_id,position,point_id,point_name,label,photo_required,result)
SELECT 'JC-002-3','JC-002',3,'D-06','地下配电间外侧','配电间周边无堆物',FALSE,''
WHERE NOT EXISTS (SELECT id FROM nf_task_item WHERE id='JC-002-3');
INSERT INTO nf_task_item(id,task_id,position,point_id,point_name,label,photo_required,result)
SELECT 'JC-003-1','JC-003',1,'D-01','一层东侧疏散通道','疏散通道保持畅通',FALSE,''
WHERE NOT EXISTS (SELECT id FROM nf_task_item WHERE id='JC-003-1');
INSERT INTO nf_task_item(id,task_id,position,point_id,point_name,label,photo_required,result)
SELECT 'JC-003-2','JC-003',2,'D-02','二层东楼梯间','应急照明功能正常',TRUE,''
WHERE NOT EXISTS (SELECT id FROM nf_task_item WHERE id='JC-003-2');
INSERT INTO nf_task_item(id,task_id,position,point_id,point_name,label,photo_required,result)
SELECT 'JC-003-3','JC-003',3,'D-03','一层西侧安全出口','安全出口可正常开启',FALSE,''
WHERE NOT EXISTS (SELECT id FROM nf_task_item WHERE id='JC-003-3');

INSERT INTO nf_issue(id,site_id,point_id,point_name,source_item_id,reporter_id,request_id,title,description,priority,status,version,found_at,assignee_id,repair_due,reviewer_id)
SELECT 'GD-001','P-01','D-02','二层东楼梯间','JC-001-2','U-02','DEMO-1','应急照明异常','楼梯间应急灯切换至备用电源后未点亮。','普通','待整改',2,
       TIMESTAMPADD(DAY,-2,CURRENT_TIMESTAMP),'U-03',TIMESTAMPADD(DAY,-1,CURRENT_TIMESTAMP),'U-01'
WHERE NOT EXISTS (SELECT id FROM nf_issue WHERE id='GD-001');
INSERT INTO nf_issue(id,site_id,point_id,point_name,source_item_id,reporter_id,request_id,title,description,priority,status,version,found_at,reviewer_id,onsite_by,onsite_text,onsite_event_id,last_repairer_id)
SELECT 'GD-002','P-01','D-01','一层东侧疏散通道','JC-001-1','U-02','DEMO-2','疏散通道堆物','疏散通道堆放纸箱。','普通','待复验',2,
       TIMESTAMPADD(DAY,-2,CURRENT_TIMESTAMP),'U-01','U-02','已现场清理纸箱。','DEMO-AISLE-REPORT','U-02'
WHERE NOT EXISTS (SELECT id FROM nf_issue WHERE id='GD-002');

INSERT INTO nf_issue_event(id,issue_id,sequence_no,actor_id,actor_name,action_name,event_text,event_at)
SELECT 'DEMO-LIGHTING-REPORT','GD-001',1,'U-02','林晨','上报','楼梯间应急灯切换至备用电源后未点亮。',TIMESTAMPADD(DAY,-2,CURRENT_TIMESTAMP)
WHERE NOT EXISTS (SELECT id FROM nf_issue_event WHERE id='DEMO-LIGHTING-REPORT');
INSERT INTO nf_issue_event(id,issue_id,sequence_no,actor_id,actor_name,action_name,event_text,event_at)
SELECT 'DEMO-LIGHTING-ASSIGN','GD-001',2,'U-01','周宁','派单','指派陈工处理应急照明故障。',TIMESTAMPADD(DAY,-2,CURRENT_TIMESTAMP)
WHERE NOT EXISTS (SELECT id FROM nf_issue_event WHERE id='DEMO-LIGHTING-ASSIGN');
INSERT INTO nf_issue_event(id,issue_id,sequence_no,actor_id,actor_name,action_name,event_text,event_at)
SELECT 'DEMO-AISLE-REPORT','GD-002',1,'U-02','林晨','上报并记录当场改正','已现场清理纸箱。',TIMESTAMPADD(DAY,-2,CURRENT_TIMESTAMP)
WHERE NOT EXISTS (SELECT id FROM nf_issue_event WHERE id='DEMO-AISLE-REPORT');
INSERT INTO nf_issue_event(id,issue_id,sequence_no,actor_id,actor_name,action_name,event_text,event_at)
SELECT 'DEMO-AISLE-ACCEPT','GD-002',2,'U-01','周宁','受理当场改正','转入复验。',TIMESTAMPADD(DAY,-1,CURRENT_TIMESTAMP)
WHERE NOT EXISTS (SELECT id FROM nf_issue_event WHERE id='DEMO-AISLE-ACCEPT');

INSERT INTO nf_attachment(id,owner_id,name,media_type,byte_length,stored_name,created_at,task_item_id,issue_event_id)
SELECT 'DEMO-LIGHTING','U-02','检查时的应急照明','image/webp',77904,'demo-lighting.webp',CURRENT_TIMESTAMP,NULL,'DEMO-LIGHTING-REPORT'
WHERE NOT EXISTS (SELECT id FROM nf_attachment WHERE id='DEMO-LIGHTING');
INSERT INTO nf_attachment(id,owner_id,name,media_type,byte_length,stored_name,created_at,task_item_id,issue_event_id)
SELECT 'DEMO-AISLE','U-02','清理后的通道','image/webp',163676,'demo-aisle.webp',CURRENT_TIMESTAMP,NULL,'DEMO-AISLE-REPORT'
WHERE NOT EXISTS (SELECT id FROM nf_attachment WHERE id='DEMO-AISLE');
