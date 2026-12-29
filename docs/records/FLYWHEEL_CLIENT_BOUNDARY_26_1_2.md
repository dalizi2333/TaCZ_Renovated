# 26.1.2 客户端类加载检查

2026-12-30，Java 25，NeoForge 26.1.2.126，Flywheel-AIC 1.0.7.3。

## 范围

开发客户端在完整加载后弹出 OnlyIn 警告。查阅本机 NeoForge 源码 `net.neoforged.neoforge.common.OnlyInWarningsHandler#<init>(net.neoforged.fml.ModContainer)`，构造器在开发环境检查模组文件中的注解并报告 `loadwarning.neoforge.onlyin`。删除 22 个文件中的 51 处旧侧标记和相应导入，保留既有方法体、客户端注册点和两端握手。公共签名可见不代表允许在专服调用客户端渲染方法。

## 本机证据

- `test jar` 完成，13 个测试通过。`scripts/check_release_consistency.sh --strict` 通过，沿用原版本号。
- 对照同版本上游的公开签名。API 范围 153 个类型、1,248 个成员，完整范围 1,417 个类型、10,129 个成员，均未发现缺失。该检查只比较结构。
- NeoForge 真实客户端、专服加载本项目、YSM-AIC、DokiMobs AIC、SlashBlade Resharped AIC 和独立 Flywheel-AIC，另提供 Eyelib。每端由 5 个主文件提供 8 个受检 ID，资产服务实例为 1。客户端到达标题界面。检查两端启动输出，未见上述注解警告和加载错误。
- 两端各执行缺少依赖、仅官方 Flywheel 1.0.7、扩展过旧三种负例，均在加载时拒绝。复现使用 Flywheel-AIC 仓库的 `neoforge/src/verification/distribution/load.ps1`，把 DokiMobs 和拔刀剑 JAR 传入 `-AdditionalHosts`，Eyelib 传入 `-Libraries`。

这些检查覆盖客户端入口和专服启动。枪械动作、外观和授权的独立场景见 [既有记录](FLYWHEEL_INSTALL_26_1_2.md)。
