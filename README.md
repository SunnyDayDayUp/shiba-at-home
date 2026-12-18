# 小柴到家 · Shiba at Home

PICO Space Program 中国区参赛作品 · Spatial 空间应用创作 · v1.0.0

![小柴到家 · 公园追球概念海报](docs/park.jpg)

把一颗球扔到茶几旁，看小柴怎么把它送回来。过道够宽时，它会绕开家具转身。遇到只能直进直退的窄道，它会尝试叼着球倒退，在你身边等你接球。收起控制台，它还能自己在房间里探索。

[观看 19 秒 PICO 模拟器实录](docs/pico-gait.mp4) · [客厅叼球概念图](docs/home.jpg) · [茶几互动概念图](docs/table.jpg)

海报和详情图是概念插画。视频记录公园版中的动作表现。默认启动房间版，戴上头显后，背景是你自己的房间。

## 第一次体验

1. 在支持 PICO Spatial SDK 的头显中打开「小柴到家」，选「迷你 40%」。允许空间识别，慢慢看向脚前地面、家具边缘和通道。空地很小时可选「口袋 20%」。
2. 点「等候」，记住小柴脚下的位置，转头再回看。点「自主」让它继续走动。重扫期间如果脚下暂时不可通行，小柴会停在原处。
3. 面向一段已扫描的空地，点「一键扔球」。先看它追球、叼起、送回和放下，再试手势。体力不足时让它休息一会儿。
4. 在系统窗口里移动或收起控制台。点小柴可重新打开，结束时选「退出应用」。

## 用手和小柴玩

允许手部追踪，把手保持在头显视野内。按钮显示「关闭手势」表示追踪已开启。

| 想做什么 | 怎么做 |
| --- | --- |
| 扔球 | 点「扔球」，张手靠近或指向球，出现光圈后捏合。向空地轻挥并松开。若脚边追踪困难，点「辅助拿球」，在视野内张手再捏合。 |
| 接球 | 小柴送回球时，伸手到嘴边捏合。没接住时它会放下。手停稳后松开算轻放，可点「捡回这颗球」。 |
| 摸头 | 点「坐下」，把掌心放在虚拟头顶附近，缓慢移动后停一会儿，观察耳朵和鼻尖的反应。 |
| 拍地 | 空手掌心向下，在同一处空地上方轻拍两次。小柴会尝试走过去卧下。 |
| 上茶几 | 先扫到桌面、边缘和落脚处，等面板显示台面类型和高度，再在光圈上方轻拍两次。点「召回」下台。 |

手势无需接触真实物体。留意身边的人和家具。追踪遮挡、玻璃反光、台面太小或回程不通都会影响互动。球能飞过的地方，小柴未必能走过去。遇到受阻提示时，扫一遍球和小柴之间的地面，或用面板召回。

## 从源码运行

使用 JDK 21、Android SDK 35 和项目内的 Gradle Wrapper。目标设备为 arm64-v8a，PICO Spatial SDK BOM 为 6.3.4。

```sh
./gradlew :app:assembleDebug
```

默认构建房间版，应用 ID 为 `com.sunnydaydayup.shibaathome`。输出位于 `app/build/outputs/apk/debug/app-debug.apk`。空间识别和手势分别使用 SPATIAL_DATA 和 HAND_TRACKING 权限。房间版仅打包黑柴与球，运行模型随仓库提供，无需 Git LFS。

可选参数 `-PparkSim=true` 启动虚拟公园，`-ProomMR=false` 启动步态预览。构建完成并缓存 Kotlin 依赖后，设置好 `JAVA_HOME` 并运行 `bash tools/park/check.sh`，可复现寻路、动作、手势输入和捡球的模拟测试。实际空间扫描和手部追踪需在头显上验证。

## 实现与素材

- [房间感知与交互](app/src/main/java/com/example/virtualdogwalk/p4e7a91c2/room) 将平面和网格转换为可行走区域，按体型判断通道、转身空间和台面支撑。
- [动作与自主行为](app/src/main/java/com/example/virtualdogwalk/p4e7a91c2/park) 结合体力、兴奋、好奇与亲密状态选择动作，并驱动黑柴的 37 个关节和 3 个蒙皮。
- [模型资源](app/src/park/assets/park) 包括黑柴、球和可选公园。公园使用 Poly Haven 的 CC0 纹理 [Leafy Grass](https://polyhaven.com/a/leafy_grass)、[Gravelly Sand](https://polyhaven.com/a/gravelly_sand) 和 [Wood Table 001](https://polyhaven.com/a/wood_table_001)。
