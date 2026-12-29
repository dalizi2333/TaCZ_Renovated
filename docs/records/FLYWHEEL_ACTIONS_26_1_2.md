# TaCZ 动作和 YSM-AIC 联调

Minecraft 26.1.2、NeoForge 26.1.2.126、Java 25。独立安装 [Flywheel-AIC](FLYWHEEL_INSTALL_26_1_2.md) 和 TaCZ-AIC。第三人称持枪动作可在客户端安装官方 [Player Animation Library 1.3.1](https://modrinth.com/mod/player-animation-library/version/akwsPdPB)（PAL）。YSM-AIC 可选。使用其他动作模组时单独满足其依赖。

## 数据与绘制

- `PlayerAnimatorCompat` 注册下半身、循环上身、单次上身和旋转四层。由 TaCZ 驱动枪械状态，由 PAL 合成玩家部件，不向 YSM 再播放一遍。上游枪包用自己的第三人称动画配置。手枪测试的旋转层播放 `empty`，不声称有额外旋转。
- YSM-AIC 只读取本轮宿主已经计算的头、躯干、手臂及腿。宿主保留玩家整体变换和持物层。Flywheel 继续求解角色骨骼及装饰约束。角色与枪的模型授权分别判定。
- 保持兼容开关开启时，TaCZ 第一人称只在单臂提交得到确认后停画对应宿主手臂。枪身与配件仍由 TaCZ 提交。PAL 专用第一人称通道自行控制可见部位，不接管为 YSM 全身。

## 复核

在 Flywheel-AIC 工作区使用 `neoforge/src/verification/protected/run.ps1` 的 `-Actions` 选项。探针、输入标记及动作断言位于单独的验证源集。TaCZ 的游戏接口和生产包不因本轮测试发生修改。

- A 本人持枪时传 `-LocalStore SQLite -TaCZJar $ta -YsmJar $ys -Asset $avatar`。远端改为 `-Combined -LocalStore SQLite -TaCZJar $ta -YsmJar $ys -Asset $gunSkin -AvatarAsset $avatar -HostPack $gear`，让 B 持枪，A 同时观察其角色和枪。详见配套仓库[复核说明](https://github.com/dalizi2333/Flywheel-AIC/blob/26.1.2/gpu-item-vertices/docs/player-animation.md)。
- 仅 PAL 时追加 `-PalJar $pal`。需要双剑过渡时再传 `-BetterCombatJar $bc -ClothJar $cloth`。去掉三个参数可验证缺省路径。

## 本机结果

2026-12-30 实测官方 PAL 1.3.1+mc.26.x，分别在本机与旁观视角观察到 `hold_lower`、`hold_upper`、`empty`、`aim_upper`、`aim_fire_upper`、`reload_upper`。专服未装 PAL，确认两轮弹量从 5 到 4 再到 17。A 的两侧手臂提交都得到确认。B 未被授予角色或枪的模型。

另用双方安装的 [Better Combat 3.2.2](https://modrinth.com/mod/better-combat/version/YPa9bdAg)、PAL 和 Cloth Config 26.1.170，在换弹后切换双剑，再恢复原物品。两个视角均观察到正向和镜像攻击，左右臂局部骨骼都有转动。B 持剑时另查到真实主副手分别使用铁剑和钻石剑。两轮第一人称专用通道各观测 87 次，YSM 全身替换均为 0。撤权与断线检查通过，B 的模型载荷为 0 字节。结果限此次组合，未涵盖全部枪包、武器、伤害计算或其他相机模组。
