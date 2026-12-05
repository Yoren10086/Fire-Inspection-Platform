INSERT IGNORE INTO nf_user (id, name, role, phone, password_hash, demo_access) VALUES
    ('U-01', '周宁', 'admin', '010-00000001', '310000$vtQrjvypNz5jTaMGYYJEZg$CkIb-OM95fc449diNUYfFISZ_EjQ8lES7UO5O-hkC7c', TRUE),
    ('U-02', '林晨', 'inspector', '', '310000$ibRYBOKhR2UvZVfO59N5og$Anftb7jXYrHsVhMuhfdXTgOHYEcG03thybzcDT0pxVI', TRUE),
    ('U-03', '陈工', 'repairReviewer', '', '310000$zEX6n2JJ-t_jGNUZJMhQww$mUswpP8SzIDGKWhAPY2HK5I3muh0QEw3ACXV-V8sT6E', TRUE),
    ('U-04', '许静', 'reviewer', '', '310000$G8qPiq3TrX5KsbEjmISpJg$ASHwUHYjjoTQvznBkk-cX7DHbfurC7bgamKpVC1E_Go', TRUE),
    ('U-05', '赵敏', 'contact', '010-00000002', '310000$-nT7yNkw-oGN1stN1CY4nw$vRYv9YarAl4-wZMommg0V29iFGkxDyoq7RQfZmlPq1I', TRUE),
    ('U-06', '吴悦', 'contact', '010-00000003', '310000$pdtD7PEBdIi7s_36HrArgA$bfQH4Gyu7_CcPrO-awZEz1GPaXsoKiiyNDD_ABQLeyk', TRUE),
    ('U-07', '宋岚', 'contact', '010-00000004', '310000$OIO_lJS3vpThRU3NAZuYFw$H1x1wIYdW36IWwUKCDdPMmq9PDvoA4k3h4F-KDYekg8', TRUE),
    ('U-08', '顾明', 'signer', '', '310000$UBK2Hm53xQlo6722vcoluA$Wp1hC54guurVv1LeBdlUA-FaJ738fbjxpIq-TuT08H8', TRUE);

INSERT IGNORE INTO nf_site (id, name, manager_id, reviewer_id, primary_id, backup_id) VALUES
    ('P-01', '教学楼', 'U-01', 'U-01', 'U-05', 'U-07'),
    ('P-02', '商业楼宇', 'U-01', 'U-01', 'U-06', 'U-07');

INSERT IGNORE INTO nf_user_site (user_id, site_id) VALUES
    ('U-01', '*'),
    ('U-02', '*'),
    ('U-03', '*'),
    ('U-04', '*'),
    ('U-05', 'P-01'),
    ('U-06', 'P-02'),
    ('U-07', '*'),
    ('U-08', '*');

INSERT IGNORE INTO nf_point (id, site_id, name, active, position) VALUES
    ('D-01', 'P-01', '一层东侧疏散通道', TRUE, 1),
    ('D-02', 'P-01', '二层东楼梯间', TRUE, 2),
    ('D-03', 'P-01', '一层西侧安全出口', TRUE, 3),
    ('D-04', 'P-02', '北侧安全出口', TRUE, 1),
    ('D-05', 'P-02', '一层服务台', TRUE, 2),
    ('D-06', 'P-02', '地下配电间外侧', TRUE, 3);

INSERT IGNORE INTO nf_template (id, site_id, name) VALUES
    ('M-01', 'P-01', '教学楼日常防火检查'),
    ('M-02', 'P-02', '商业楼宇营业前检查');

INSERT IGNORE INTO nf_template_item (template_id, point_id, label, photo_required, position) VALUES
    ('M-01', 'D-01', '疏散通道保持畅通', FALSE, 1),
    ('M-01', 'D-02', '应急照明功能正常', TRUE, 2),
    ('M-01', 'D-03', '安全出口可正常开启', FALSE, 3),
    ('M-02', 'D-04', '安全出口畅通', TRUE, 1),
    ('M-02', 'D-05', '灭火器在位、压力正常', FALSE, 2),
    ('M-02', 'D-06', '配电间周边无堆物', FALSE, 3);
