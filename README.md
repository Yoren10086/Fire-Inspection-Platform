# 消防安全自查系统

系统服务于开展内部消防自查的单位。检查任务记录清单填写与归档，隐患工单记录上报、受理、整改、复验、签认和紧急接报。检查完成后，关联的未销项工单仍可继续处理。

## 本地演示

使用 Java 17、Maven 3.9 和 Node.js 20 或 22。在项目根目录打开两个终端。

```powershell
cd server
mvn package -DskipTests
java -jar target/nfcc-server-1.0.0.jar --spring.profiles.active=demo
```

```powershell
cd web
npm ci
npm run dev
```

打开 [消防安全自查系统](http://localhost:5173/)。演示模式使用文件型 H2，初次启动会初始化教学楼、商业楼宇、两个清单模板和示例工单。数据库和上传照片保存在 `server/data`。演示账号可通过页面右上角切换，也可以用账号和密码 `123456` 登录。

| 账号 | 姓名 | 职责 |
| --- | --- | --- |
| U-01 | 周宁 | 消防管理、发布、受理、复验和签认 |
| U-02 | 林晨 | 两处场所的检查员 |
| U-03 | 陈工 | 整改兼复验，自行整改的工单须由其他人复验 |
| U-04 | 许静 | 复验 |
| U-05 | 赵敏 | 教学楼主接报人 |
| U-06 | 吴悦 | 商业楼宇主接报人 |
| U-07 | 宋岚 | 两处场所的备用接报人 |
| U-08 | 顾明 | 签认 |

### 演示路径

1. 用周宁发布教学楼任务，分配给林晨。切换到林晨，在检查任务中将两个检查项记为异常并分别上报。可为一项勾选「已当场改正」并上传照片。填写剩余检查项后提交并归档。
2. 用周宁受理，将当场改正工单转入复验，将另一张工单派给陈工。用陈工上传证据并提交整改。用周宁退回，填写原因。陈工补齐证据后再次提交。周宁复验通过并同时签认，或由顾明单独签认。
3. 用林晨在商业楼宇独立上报紧急隐患。选定点位，填写问题描述并提交。用吴悦或宋岚在「我的待办」中确认接报。回到台账可查看接报人、确认时间和原工单处置状态。

## MySQL 启动

在 MySQL 中创建空库 `nfcc` 并授予应用账号建表和读写权限。后端启动时执行 `core-schema.sql` 和 `workflow-schema.sql`。用 `mysql-demo` profile 启动即可在独立的演示库中加载同一套示例数据。

```sql
CREATE DATABASE nfcc CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
```

```powershell
cd server
$env:NFCC_DB_URL = 'jdbc:mysql://localhost:3306/nfcc?characterEncoding=UTF-8&connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true'
$env:NFCC_DB_USER = 'nfcc'
$env:NFCC_DB_PASSWORD = '<数据库账号密码>'
$env:NFCC_ADMIN_PASSWORD = '<初始管理员密码>'
mvn package -DskipTests
java -jar target/nfcc-server-1.0.0.jar
```

初始管理员账号是 `U-01`。首次登录后，在「基础配置」中创建场所、授权账号、设置默认管理人和复验人，配置接报人以及检查模板。可通过 `NFCC_UPLOAD_DIR` 指定照片存储目录。

前端在 `web` 运行 `npm run build`，产物位于 `web/dist`。部署时由 Web 服务器发布 `dist`，并将同源 `/api/` 转发到 Spring Boot。使用 HTTPS 部署时可将 `NFCC_SECURE_COOKIE` 设置为 `true`。开发端口改动后，可设置 `NFCC_API_TARGET` 指向后端。
