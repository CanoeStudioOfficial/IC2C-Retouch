# IC2C-Retouch

针对 **IC2Classic 1.12.2 1.5.15** 的运行时修复补丁，使用 **Core ASM** 实现，不依赖 Mixin。

## 这个补丁主要干嘛

IC2C 会在 `config/ic2/` 下生成配方配置文件，并记录大量配方 ID。旧版本残留、整合包更新或附加模组使用不稳定 ID 时，`ic2craftingRecipes.json` 和 `ic2machineRecipes.json` 里的过期 `true` 条目不会清理，文件会越来越大。每次启动 IC2C 都会把整个文件读成字符串再解析，文件大时会增加启动时间、内存峰值，极端情况下导致内存不足。

本补丁在不替换 IC2C 配方系统、不改变内置配方、不破坏 addon/存档兼容性的前提下，修复这个问题，并顺带修补几个 IC2C 本身的设计缺陷。

## 主要修复内容

### 1. 配方配置 JSON 读取与清理

涉及文件：

- `config/ic2/ic2craftingRecipes.json`
- `config/ic2/ic2machineRecipes.json`

修改内容：

- 加载时流式读取，不再把整个文件读成字符串；
- 只保留 `false`（用户禁用）条目，跳过 `true` 默认条目，避免旧文件整体进入内存；
- 保存时清理本次启动未注册到的过期 `true` 条目；
- 所有 `false` 禁用项始终保留，配方禁用功能不变；
- 内容没有变化时不重写文件；
- 统一使用 UTF-8 读写。

### 2. 禁用旧版 RecipeResolver 输出

IC2C 1.5.15 中 `RecipeResolver.init()` 已经是空实现，但 `RecipeResolver.resolve()` 仍可能生成大量 `config/ic2/recipes/*.json`。本补丁将 `resolve()` 置空，避免重新生成这类文件；旧目录可以手动删除，不影响运行。

### 3. 声音分类音量配置修复

修复 `AudioManagerClient.updateSoundType` 中三个分支都错误写入 `masterVolume` 的问题。现在会正确保存对应分类的音量。

### 4. 配置保存批量化

`IC2Config.setValue` 原来每次修改一个值都会立刻重写 `ic2.cfg`，拖动音量滑块或同步配置时会频繁写盘。现在改为记录待保存配置：

- 等待约 500ms 空闲后批量保存；
- 世界卸载或服务器停止时强制保存。

### 5. RecipeInputIgnoreNBT 哈希修复

`RecipeInputIgnoreNBT` 计算配方 ID 时原来仍然把 NBT 算进去，和类名语义不一致。现在该分支不再读取 NBT，配方 ID 不再受 NBT 影响。

### 6. 机器配方 ID 稳定化

- `RecipeManager.getRecipeID` 改为迭代实现，避免递归栈溢出；
- `customMachineRecipes.json` 中的自定义机器配方 ID 从固定 `customRecipe` / `customRecipe_N` 改为基于内容的 `customRecipe_<hash>`，不再因为插入或删除配方导致后续 ID 整体偏移。

### 7. 贴图资源流关闭

`SubIconManager.loadSheet` 读取贴图后现在会关闭 `InputStream`，避免反复重载资源时泄漏文件句柄。

### 8. CraftTweaker 与 JEI 配方同步

- 模组依赖声明 `after:ic2;before:crafttweaker`，确保 IC2C 先注册配方，CraftTweaker 再执行 `recipes.remove` / `recipes.add`，最后 JEI 构建配方列表；避免 CraftTweaker 的删除动作发生在 IC2C 注册配方之前，导致 JEI 继续显示未修改的旧配方。
- `AdvancedRecipeManager.getRecipes()` 返回前会过滤掉已经从 `ForgeRegistries.RECIPES` 移除的配方，避免 `ClassicRecipes.advCrafting.getRecipes()` 继续暴露被 CraftTweaker 移除的旧配方。

## 实现方式

- 入口：`com.canoestudio.ic2cretouch.asm.IC2CRetouchCorePlugin`
- 转换器：`com.canoestudio.ic2cretouch.asm.IC2CRetouchTransformer`
- 运行时逻辑：`com.canoestudio.ic2cretouch.RetouchHooks`
- 构建配置：`use_mixins = false`，`is_coremod = true`

ASM 只负责在目标类方法上接线，具体逻辑放在 Java 辅助类中，尽量降低对 IC2C 原实现的侵入。

## 兼容性说明

- 目标版本为 **IC2Classic 1.12.2 1.5.15**；其他版本方法签名可能不同，需要重新核对。
- **仅适用于 IC2Classic**，不兼容 IC2 Experimental（IC2 实验版）或其他 IC2 分支。两者虽然都可能使用 `ic2` 作为 modid，但类结构和配方实现不同，本补丁针对的是 IC2Classic 的 `ic2.core.item.recipe.AdvRecipeBase`、`ic2.core.block.machine.recipes.managers.RecipeManager` 等类，不能用于 IC2 Experimental。
- 不替换 IC2C 的 `ClassicRecipes`、`IMachineRecipeList`、`AdvRecipeBase` 等核心对象，保留原有 API 和存档兼容。
- 原版工作台里的 IC2C 机器合成配方本身是 Forge `IRecipe`，CraftTweaker 的 `recipes.remove` / `recipes.addShaped` 可以直接操作；本补丁会调整加载顺序并同步 JEI，不会替换 `AdvRecipeBase`。
- IC2C 的机器物品注册名和 Forge 配方名会被 Forge 转为小写，例如 `<ic2:blockmachinelv:3>` 是 Macerator，配方名应写 `ic2:shaped_tile.blockmacerator_127744036`，不要使用大写 `blockMachineLV` / `blockMacerator`。
- IC2C 机器加工配方仍然使用 `ClassicRecipes` 自己的管理器，不在 Forge 配方注册表里，CraftTweaker 通用 `recipes.remove` 不能直接修改；需要继续使用 `ic2machineRecipes.json` 的 `false` 禁用项，或后续单独做 CraftTweaker 桥接。
- 由于自定义机器配方 ID 改为内容哈希，之前 `ic2machineRecipes.json` 中针对 `customRecipe` / `customRecipe_N` 的禁用项需要重新禁用一次；旧的 `false` 条目本身不会被删除。
- `config/ic2/recipes` 旧目录不会被加载，可以手动删除。
