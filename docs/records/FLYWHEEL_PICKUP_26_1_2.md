# 26.1.2 授权枪械拾取动画与 Iris 实测

## 从地面实体切换到拾取动画

上一版的[独立网格测试](FLYWHEEL_IRIS_26_1_2.md)分别验证了手部和他人主手，丢地时已经关掉光影。新测试让 A 持有已授权的带标记枪，在丢地前开启光影，直到 B 捡起并稳定持枪后才关闭。B 全程未获授权。两端都有普通同款枪。

基线构建 `dfc6548` 中，A 的 623 帧里有 1 帧既没提交地面枪，也没提交拾取动画或 B 主手的标记枪。下一帧拾取动画出现。未观察到标记枪退回原枪。问题发生在客户端移除物品实体和下一次游戏刻将粒子加入可绘制分组之间。

[收包钩子](../../src/main/java/com/tacz/guns/mixin/client/GunPickupPacketMixin.java)保留游戏原有处理。只在整件拾取、已安装会话模型并启用网格适配时记录游戏已创建的拾取粒子、目标和版本号。记录属于当前粒子引擎，不持有授权模型、贴图或顶点缓冲。

[绘制钩子](../../src/main/java/com/tacz/guns/mixin/client/GunPickupParticlesMixin.java)在世界 GPU 路径可用、粒子存活且授权版本仍一致时，从同一个粒子提取时间零的起始姿态。辅助组只用于当次提取，每次使用后清空。游戏自行推进和移除粒子。游戏刻结束或引擎清空时丢弃待处理引用。模型的实际绘制继续在 flush 时按实例检查授权。未装 Flywheel、没有模型授权、单纯换色和普通物品不会得到这个额外姿态。

## 接口依据

以下均取自本机 NeoForge 26.1.2.126 的 Minecraft patched sources（①）。

- `ClientPacketListener#handleTakeItemEntity(ClientboundTakeItemEntityPacket)` 根据 `getItemId()` 找到实体，提取渲染状态并调用 `ParticleEngine#add(Particle)`，随后按 `getAmount()` 减少物品数。物品栈为空就移除实体。钩子只调用一次原有的 add。
- `ParticleEngine#add(Particle)` 将通过上限检查的粒子放入 `particlesToAdd`。`tick()` 在更新已有分组后处理该队列。`clearParticles()` 和换世界会清空队列。`extract(ParticlesRenderState, Frustum, Camera, float)` 只遍历已加入的分组。
- `ItemPickupParticleGroup(ParticleEngine)` 继承 `ParticleGroup#add(Particle)` 和 `getAll()`。`extractRenderState(Frustum, Camera, float)` 复制实例列表，可在加入 `ParticlesRenderState` 后清空辅助队列。原版拾取动画持续三个游戏刻，允许与持枪短暂重叠。

## 本机复测

使用 JDK 25，NeoForge 26.1.2.126，构建时使用本机缓存的 ModDevGradle 2.0.141 和编译依赖，未改动版本属性。A 运行 Iris 1.11.4、Sodium 0.9.2、Complementary Unbound r5.8.1，B 为无光影对照。在配套 Flywheel-AIC 中按 `docs/flywheel-aic-postgres.md` 的三附件示例运行 `-Parts -Instances -Observers -IrisFixture`。专服使用正常丢弃与拾取逻辑，同时固定掉落位置、调整玩家位置以便比较。只接收服务端发给当前观察者的授权数据。

首轮修复后 A 观察 613 帧。增加世界 GPU 可用性检查和辅助组复用后再测 603 帧。两轮各有一次排队姿态提取，A 均无完全空白、无原枪回退。最终构建的结果如下。

| 场景 | A 标记枪顶点 | A 连续稳定帧 | B 标记枪顶点 | B 连续稳定帧 |
|---|---:|---:|---:|---:|
| A 手持 | 5,784 | 82 | 264 | 81 |
| 地面 | 5,784 | 82 | 264 | 81 |
| B 手持 | 5,784 | 81 | 264 | 81 |

A 交接期间有 9 帧在两个位置都提交了枪身，包含放下手中枪和拾取动画。第 516–517 帧当前主手和地面实体都查不到标记，拾取姿态仍通过深度测试。第 518 帧 B 主手出现。手部和世界共上传两次，地面缓冲在 B 主手复用。B 的 658 帧中有 12 帧处在原版换手动画，未绘制标记枪。B 没有取得受保护模型或提交其网格。三件附件和半透明镜片都属于公开宿主。

以上为本地双客户端的一次最终构建观测。没有模拟长延迟、丢包、服务器插件延后装备或第三方替换粒子引擎的情况。未延长游戏自带的拾取动画，也不替代收起和抬手动作。
