# ChronicleTavern（编年史酒馆）

基于 Spring Boot 3 + MyBatis-Plus + MySQL 9.x 与 Vue 3 + Vite + TypeScript + Element Plus + Tailwind CSS 构建的多用户沉浸式 AI 角色扮演与多线 RPG Web 应用。

## 环境要求

- OpenJDK 17
- Maven 3.9+
- Node.js 24+ & pnpm 12+
- MySQL 9.x（默认连接 `127.0.0.1:3306`，可通过环境变量 `DB_USERNAME` / `DB_PASSWORD` / `DB_URL` 覆盖）

## 一键启动

```bash
# 1. 一键初始化数据库（幂等）并同时启动前后端开发服务
./scripts/dev.sh
```

启动后访问：
- 前端界面：http://localhost:5173
- 后端健康检查：http://127.0.0.1:8080/api/health

## 分别启动与测试

```bash
# 仅初始化数据库（幂等，创建 chronicle_tavern 与 chronicle_tavern_test）
./scripts/init-db.sh

# 运行后端真实 MySQL HTTP 端到端集成测试
cd backend && mvn test

# 前端类型检查与生产构建
cd frontend && pnpm install && pnpm build
```

## 目录结构

- `sql/init.sql`：幂等建库与 8 张核心表初始化脚本
- `backend/`：Spring Boot 3 + MyBatis-Plus 后端工程
- `frontend/`：Vue 3 + Vite + TypeScript + Element Plus + Tailwind CSS 前端工程
- `scripts/`：一键初始化与双端联调启动脚本
