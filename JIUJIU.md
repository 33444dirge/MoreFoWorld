# MoreFoWorld 1.16.0-jiujiu-respawnfix2
基于 jiujiu 分支 a417406 的维护源码。Minecraft 26.2，JDK 25。
保留死亡时按 respawn.yml、world-spawn.yml 记录目标的规则。Shiroha 的区域重生路径重新添加玩家；监听 Paper EntityAddToWorldEvent，仅处理已有死亡请求的存活玩家。保留床／锚优先、玩家实体调度延迟一 tick、teleportAsync 及退出／停用清理。不依赖 Luminol 专属事件。
构建须有 Folia 26.2 开发包和上游世界卸载所需的 Canvas API；可选提供本地目标 Shiroha API。例（替换成本机依赖路径）：
.\gradlew.bat clean build "-PfoliaDevBundleVersion=26.2.build.7-beta" "-PcanvasApiJar=D:/deps/canvas-api.jar" "-PrespawnApiJar=D:/deps/shiroha-api-26.2-SNAPSHOT.jar"
本次仅作源码级核对，未执行构建、回归测试及进服验收。
