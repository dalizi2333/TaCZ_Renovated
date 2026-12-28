# 26.1.2 共享资产服务验收

开发探针沿用[手部验收记录](FLYWHEEL_HAND_26_1_2.md)的游戏 API 及绘制计数。测试状态来自本仓库的 `ItemSkins#revision(Identifier)` 与 `FlywheelProbe#drawn(boolean, int)`。没有新增正式包 API。服务器查询、租期和资源授权由配套 Flywheel 实现。

测试服设置 `FW_REGISTRY_PORT`、`FW_TOKEN`、`FW_ADAPTER=tacz:display`、`FW_TARGET=fwprobe:gear`，并仅在开发探针设置 `FW_PROBE_REGISTRY=true`。按 Flywheel 的 `tools/asset-service/README.md` 对测试玩家授权且装备 Mare-io 后运行 `runProbe -PwithFlywheel -PprobeSkins=true`。不要同时启用本机文件演示或 YSM 联测。

本机 26.1.2.126 内置服在两次连接中的每次资源重载前后各测 60 帧。等待 `TACZ_REGISTRY_WAIT_OUTAGE` 后停用单独的测试数据库。观察到 `TACZ_REGISTRY_EXPIRED` 和原始 264 顶点后重启数据库。看到 `TACZ_REGISTRY_WAIT_REVOKE` 和恢复的 5,784 顶点后从另一进程撤权。最终 `TACZ_ORIGINAL_MESH_RESTORED` 和 `TACZ_FLYWHEEL_PROBE_PASS` 通过。尚未验证远程专用服和多人。
