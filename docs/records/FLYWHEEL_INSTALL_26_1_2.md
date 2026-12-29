# 26.1.2 双端依赖、R1-hotfix 与手臂提交

2026-12-30 · Minecraft 26.1.2 · Java 25 · NeoForge 26.1.2.126 · Flywheel-AIC 1.0.7

## 来源与构建

上游 `q14433686-arch/TaCZ_Renovated` 的 `26.1.2` 从 `400b986` 更新至 `1e75b26eef69bd977a0d88a9f0acf6543e2c5a0b`，合并提交 `a162185`。保留上游弹药来源、退弹、配件变体和槽位、射击与换弹事件、连发排程和动画逻辑。渲染接入点跟随 TML 移至 `cn.sh1rocu.tacz.compat.meshloader`。保留工作台配方延迟查询、枪架占位标记和视模闪光。工作台对照探针在 `GunSmithTableScreen.renderLeftModel` 内固定 `com.tacz.guns.util.time.ClientGunTime.nowMillis() : long`。不再拦截系统时钟。

本机的 ABI 对照使用同一套 Java 25、Gradle 9.8.1、ModDevGradle 2.0.141、NeoForge 26.1.2.126 与相同可选 API 编译输入。对应本机缓存覆盖，不修改上游构建默认值。干净基线取自上述上游提交的 Git 归档。Flywheel-AIC 的 `neoforge/src/verification/distribution/HostAbi.java` 读取 Java class 文件，检查可见性、继承、静态属性和描述符。`com/tacz/guns/api/` 检查 153 个类型及 1,248 个成员，完整检查 1,417 个类型及 10,129 个成员。两轮都没有缺项。该对照不承诺任意 Mixin 注入点、旧渲染回调或行为兼容。

## 发行契约

元数据在同一个文件注册 `tacz` 和 `tacz_aic`。两者都要求 `flywheel_aic [1.0.7,1.1)` 双端安装。通用的 `AicExtension` 只安装一次服务端模型编译器。运行时文件由整合包单独安装。开发用 `compileOnly`、`localRuntime` 和 FML 测试用 `testRuntimeOnly` 不进入发行 JAR。独立编译的 Java 21 模型库仍可离开游戏运行。

## 第一人称

从本机 NeoForge 26.1.2.126 的 patched sources 核对 `net.minecraft.client.renderer.entity.player.AvatarRenderer#renderRightHand` 和 `renderLeftHand`。两者接受 `(PoseStack, SubmitNodeCollector, int, Identifier, boolean, AbstractClientPlayer)` 并返回 `void`。它们调用 `net.neoforged.neoforge.client.ClientHooks.renderSpecificFirstPersonArm(PoseStack, SubmitNodeCollector, int, AbstractClientPlayer, HumanoidArm) : boolean`。NeoForge sources 表明该方法向事件总线发布 `RenderArmEvent`，取消成功会跳过原版手臂。

从配套 API 源码核对 `dev.engine_room.flywheel.api.skin.ArmSubmission.begin(PoseStack, HumanoidArm, boolean) : ArmSubmission`、`claimed() : boolean` 和 `close() : void`。TaCZ 只包住当前手臂调用，YSM 按姿态栈对象和左右手匹配，在成功绘制后调用 `acknowledge() : void`。TaCZ 据此跳过初始角度重置和原版手臂的闪光叠层。禁用兼容、目镜外裁剪、缺少手臂或不适用的渲染目标走宿主路径。枪身与配件仍由 TaCZ 持有。保留旧 `YsmCompat.MOD_ID`、外部整枪接管入口和 Molang 状态查询。识别新 ID 不会主动宣布外部已接管枪身。

## 验收范围

- 根工程 `check` 通过，包括 6 个弹药来源测试、5 个脚本管理测试、TML 分层与 PBR、工作台配方和客户端动作任务。未把单测视为全部枪包玩法已复测。
- 配套 `audit.ps1` 会递归检查发行文件。独立客户端和专服从 JAR 启动，加载 TaCZ、YSM-AIC 和后端共五个模组容器。缺后端、只有官方 Flywheel、额外存在 `ysm` 或 `yes_steve_model` 空标识模组的四组对照都由 FML 拒绝。专服未装 Iris、Colorwheel。
- 更新后的双适配器回归使用两名未预装皮肤的客户端与 SQLite 专服，八个阶段、两项冷编译和两次授权读取。A 收到六次模型下发合计 508,458 字节，B 为零。断线释放、客户端目录和 JFR 写入检查通过。该轮覆盖资产和渲染路径，单臂握手在此轮以后加入，须用独立的持枪姿态测试验证。
