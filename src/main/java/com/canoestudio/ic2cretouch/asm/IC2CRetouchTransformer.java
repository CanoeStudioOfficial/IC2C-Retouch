package com.canoestudio.ic2cretouch.asm;

import net.minecraft.launchwrapper.IClassTransformer;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.VarInsnNode;

/**
 * Core ASM transformer for IC2C-Retouch.
 */
public final class IC2CRetouchTransformer implements IClassTransformer {

    private static final Logger LOG = LogManager.getLogger("IC2C-Retouch");
    private static final String HOOKS = "com/canoestudio/ic2cretouch/RetouchHooks";

    @Override
    public byte[] transform(String name, String transformedName, byte[] basicClass) {
        if (basicClass == null) {
            return null;
        }
        String className = transformedName != null ? transformedName : name;
        try {
            if ("ic2.core.IC2".equals(className)) {
                return transformIC2(basicClass);
            }
            if ("ic2.core.item.recipe.AdvRecipeBase".equals(className)) {
                return transformAdvRecipeBase(basicClass);
            }
            if ("ic2.core.item.recipe.AdvancedRecipeManager".equals(className)) {
                return transformAdvancedRecipeManager(basicClass);
            }
            if ("ic2.core.block.machine.recipes.managers.RecipeManager".equals(className)) {
                return transformRecipeManager(basicClass);
            }
            if ("ic2.core.audio.AudioManagerClient".equals(className)) {
                return transformAudioManagerClient(basicClass);
            }
            if ("ic2.core.platform.config.IC2Config".equals(className)) {
                return transformIC2Config(basicClass);
            }
            if ("ic2.core.platform.textures.SubIconManager".equals(className)) {
                return transformSubIconManager(basicClass);
            }
            if ("ic2.core.RecipeResolver".equals(className)) {
                return transformRecipeResolver(basicClass);
            }
        } catch (Throwable t) {
            LOG.error("Failed to transform " + className + "; keeping original class.", t);
            return basicClass;
        }
        return basicClass;
    }

    private static byte[] transformIC2(byte[] bytes) {
        ClassNode node = read(bytes);
        boolean changed = false;

        MethodNode load = method(node, "load", "(Lnet/minecraftforge/fml/common/event/FMLPreInitializationEvent;)V");
        if (load != null) {
            load.instructions.insert(new MethodInsnNode(Opcodes.INVOKESTATIC, HOOKS, "resetTracking", "()V", false));
            changed = true;
        } else {
            LOG.warn("IC2.load(FMLPreInitializationEvent) not found");
        }

        MethodNode getObject = method(node, "getObject", "(Ljava/io/File;)Lcom/google/gson/JsonObject;");
        if (getObject != null) {
            clearBody(getObject);
            getObject.instructions.add(new VarInsnNode(Opcodes.ALOAD, 1));
            getObject.instructions.add(new MethodInsnNode(Opcodes.INVOKESTATIC, HOOKS, "readJson",
                    "(Ljava/io/File;)Lcom/google/gson/JsonObject;", false));
            getObject.instructions.add(new InsnNode(Opcodes.ARETURN));
            changed = true;
        } else {
            LOG.warn("IC2.getObject(File) not found");
        }

        MethodNode saveRecipeInfo = method(node, "saveRecipeInfo", "(Ljava/io/File;)V");
        if (saveRecipeInfo != null) {
            clearBody(saveRecipeInfo);
            saveRecipeInfo.instructions.add(new VarInsnNode(Opcodes.ALOAD, 1));
            saveRecipeInfo.instructions.add(new FieldInsnNode(Opcodes.GETSTATIC,
                    "ic2/core/item/recipe/AdvRecipeBase", "obj", "Lcom/google/gson/JsonObject;"));
            saveRecipeInfo.instructions.add(new FieldInsnNode(Opcodes.GETSTATIC,
                    "ic2/core/block/machine/recipes/managers/RecipeManager", "obj", "Lcom/google/gson/JsonObject;"));
            saveRecipeInfo.instructions.add(new MethodInsnNode(Opcodes.INVOKESTATIC, HOOKS, "saveRecipeInfo",
                    "(Ljava/io/File;Lcom/google/gson/JsonObject;Lcom/google/gson/JsonObject;)V", false));
            saveRecipeInfo.instructions.add(new InsnNode(Opcodes.RETURN));
            changed = true;
        } else {
            LOG.warn("IC2.saveRecipeInfo(File) not found");
        }

        if (!changed) {
            return bytes;
        }
        LOG.info("Patched ic2.core.IC2 (recipe JSON IO and tracking reset)");
        return write(node);
    }

    private static byte[] transformAdvRecipeBase(byte[] bytes) {
        ClassNode node = read(bytes);
        boolean changed = false;

        MethodNode registerRecipe = method(node, "registerRecipe",
                "(Lic2/core/item/recipe/AdvRecipeBase;)Lic2/core/item/recipe/AdvRecipeBase;");
        if (registerRecipe != null) {
            for (AbstractInsnNode insn : registerRecipe.instructions.toArray()) {
                if (insn instanceof MethodInsnNode) {
                    MethodInsnNode call = (MethodInsnNode) insn;
                    if ("com/google/gson/JsonObject".equals(call.owner)
                            && "addProperty".equals(call.name)) {
                        InsnList after = new InsnList();
                        after.add(new VarInsnNode(Opcodes.ALOAD, 0));
                        after.add(new FieldInsnNode(Opcodes.GETFIELD,
                                "ic2/core/item/recipe/AdvRecipeBase", "recipeID", "Ljava/lang/String;"));
                        after.add(new MethodInsnNode(Opcodes.INVOKESTATIC, HOOKS, "markCraftingActive",
                                "(Ljava/lang/String;)V", false));
                        registerRecipe.instructions.insert(call, after);
                        changed = true;
                        break;
                    }
                }
            }
            if (!changed) {
                LOG.warn("AdvRecipeBase.registerRecipe addProperty call not found");
            }
        } else {
            LOG.warn("AdvRecipeBase.registerRecipe not found");
        }

        MethodNode handleRecipeEntry = method(node, "handleRecipeEntry",
                "(Lic2/api/recipe/IRecipeInput;Ljava/util/List;)Z");
        if (handleRecipeEntry != null) {
            boolean inIgnoreNbt = false;
            boolean patched = false;
            for (AbstractInsnNode insn : handleRecipeEntry.instructions.toArray()) {
                if (insn instanceof TypeInsnNode) {
                    TypeInsnNode type = (TypeInsnNode) insn;
                    if (type.getOpcode() == Opcodes.INSTANCEOF
                            && "ic2/core/item/recipe/entry/RecipeInputIgnoreNBT".equals(type.desc)) {
                        inIgnoreNbt = true;
                    }
                } else if (inIgnoreNbt && insn instanceof MethodInsnNode) {
                    MethodInsnNode call = (MethodInsnNode) insn;
                    if ("net/minecraft/item/ItemStack".equals(call.owner)
                            && ("getTagCompound".equals(call.name) || "func_77978_p".equals(call.name))
                            && "()Lnet/minecraft/nbt/NBTTagCompound;".equals(call.desc)) {
                        handleRecipeEntry.instructions.insertBefore(call, new InsnNode(Opcodes.POP));
                        handleRecipeEntry.instructions.set(call, new InsnNode(Opcodes.ACONST_NULL));
                        inIgnoreNbt = false;
                        patched = true;
                        changed = true;
                        break;
                    }
                }
            }
            if (!patched) {
                LOG.warn("AdvRecipeBase.handleRecipeEntry IgnoreNBT getTagCompound call not found");
            }
        } else {
            LOG.warn("AdvRecipeBase.handleRecipeEntry not found");
        }

        if (!changed) {
            return bytes;
        }
        LOG.info("Patched ic2.core.item.recipe.AdvRecipeBase (crafting tracking and IgnoreNBT hash)");
        return write(node);
    }

    private static byte[] transformAdvancedRecipeManager(byte[] bytes) {
        ClassNode node = read(bytes);
        MethodNode getRecipes = method(node, "getRecipes", "()Ljava/util/List;");
        if (getRecipes == null) {
            LOG.warn("AdvancedRecipeManager.getRecipes not found");
            return bytes;
        }
        clearBody(getRecipes);
        getRecipes.instructions.add(new VarInsnNode(Opcodes.ALOAD, 0));
        getRecipes.instructions.add(new FieldInsnNode(Opcodes.GETFIELD,
                "ic2/core/item/recipe/AdvancedRecipeManager", "list", "Ljava/util/List;"));
        getRecipes.instructions.add(new MethodInsnNode(Opcodes.INVOKESTATIC, HOOKS,
                "filterAdvRecipes", "(Ljava/util/List;)Ljava/util/List;", false));
        getRecipes.instructions.add(new InsnNode(Opcodes.ARETURN));
        LOG.info("Patched ic2.core.item.recipe.AdvancedRecipeManager (filter removed crafting recipes)");
        return write(node);
    }

    private static byte[] transformRecipeManager(byte[] bytes) {
        ClassNode node = read(bytes);
        boolean changed = false;

        MethodNode register = method(node, "register", "(Ljava/lang/String;Ljava/lang/String;)Z");
        if (register != null) {
            InsnList head = new InsnList();
            head.add(new VarInsnNode(Opcodes.ALOAD, 0));
            head.add(new MethodInsnNode(Opcodes.INVOKESTATIC, HOOKS, "setCurrentMachineType",
                    "(Ljava/lang/String;)V", false));
            register.instructions.insert(head);
            for (AbstractInsnNode insn : register.instructions.toArray()) {
                if (insn.getOpcode() == Opcodes.IRETURN) {
                    register.instructions.insertBefore(insn, new MethodInsnNode(Opcodes.INVOKESTATIC,
                            HOOKS, "clearCurrentMachineType", "()V", false));
                }
            }
            changed = true;
        } else {
            LOG.warn("RecipeManager.register not found");
        }

        MethodNode getRecipeId = method(node, "getRecipeID",
                "(Ljava/util/Set;Ljava/lang/String;I)Ljava/lang/String;");
        if (getRecipeId != null) {
            clearBody(getRecipeId);
            getRecipeId.instructions.add(new VarInsnNode(Opcodes.ALOAD, 0));
            getRecipeId.instructions.add(new VarInsnNode(Opcodes.ALOAD, 1));
            getRecipeId.instructions.add(new VarInsnNode(Opcodes.ILOAD, 2));
            getRecipeId.instructions.add(new MethodInsnNode(Opcodes.INVOKESTATIC, HOOKS, "getUniqueRecipeId",
                    "(Ljava/util/Set;Ljava/lang/String;I)Ljava/lang/String;", false));
            getRecipeId.instructions.add(new InsnNode(Opcodes.ARETURN));
            changed = true;
        } else {
            LOG.warn("RecipeManager.getRecipeID not found");
        }

        MethodNode loadRecipe = method(node, "loadRecipe", "(Lcom/google/gson/JsonObject;)V");
        if (loadRecipe != null) {
            int replaced = 0;
            for (AbstractInsnNode insn : loadRecipe.instructions.toArray()) {
                if (insn instanceof LdcInsnNode) {
                    LdcInsnNode ldc = (LdcInsnNode) insn;
                    if ("customRecipe".equals(ldc.cst)) {
                        InsnList id = new InsnList();
                        id.add(new VarInsnNode(Opcodes.ALOAD, 0));
                        id.add(new MethodInsnNode(Opcodes.INVOKESTATIC, HOOKS, "customRecipeId",
                                "(Lcom/google/gson/JsonObject;)Ljava/lang/String;", false));
                        loadRecipe.instructions.insertBefore(ldc, id);
                        loadRecipe.instructions.remove(ldc);
                        replaced++;
                    }
                }
            }
            if (replaced > 0) {
                changed = true;
            } else {
                LOG.warn("RecipeManager.loadRecipe customRecipe constant not found");
            }
        } else {
            LOG.warn("RecipeManager.loadRecipe not found");
        }

        if (!changed) {
            return bytes;
        }
        LOG.info("Patched ic2.core.block.machine.recipes.managers.RecipeManager (tracking and stable custom IDs)");
        return write(node);
    }

    private static byte[] transformAudioManagerClient(byte[] bytes) {
        ClassNode node = read(bytes);
        MethodNode method = method(node, "updateSoundType", "(FLic2/api/classic/audio/PositionSpec;)V");
        if (method == null) {
            LOG.warn("AudioManagerClient.updateSoundType not found");
            return bytes;
        }
        int replaced = 0;
        for (AbstractInsnNode insn : method.instructions.toArray()) {
            if (insn instanceof VarInsnNode && insn.getOpcode() == Opcodes.ALOAD
                    && ((VarInsnNode) insn).var == 0) {
                AbstractInsnNode next = nextReal(insn);
                if (next instanceof FieldInsnNode) {
                    FieldInsnNode field = (FieldInsnNode) next;
                    if (field.getOpcode() == Opcodes.GETFIELD
                            && "ic2/core/audio/AudioManagerClient".equals(field.owner)
                            && "masterVolume".equals(field.name)
                            && "F".equals(field.desc)) {
                        method.instructions.set(insn, new VarInsnNode(Opcodes.FLOAD, 1));
                        method.instructions.remove(field);
                        replaced++;
                    }
                }
            }
        }
        if (replaced == 0) {
            LOG.warn("AudioManagerClient.updateSoundType masterVolume reads not found");
            return bytes;
        }
        LOG.info("Patched ic2.core.audio.AudioManagerClient (per-type volume config writes)");
        return write(node);
    }

    private static byte[] transformIC2Config(byte[] bytes) {
        ClassNode node = read(bytes);
        int replaced = 0;
        for (MethodNode method : node.methods) {
            if (!"setValue".equals(method.name) || !method.desc.startsWith("(Ljava/lang/String;")) {
                continue;
            }
            for (AbstractInsnNode insn : method.instructions.toArray()) {
                if (insn instanceof MethodInsnNode) {
                    MethodInsnNode call = (MethodInsnNode) insn;
                    if (call.getOpcode() == Opcodes.INVOKEVIRTUAL
                            && "net/minecraftforge/common/config/Configuration".equals(call.owner)
                            && "save".equals(call.name)
                            && "()V".equals(call.desc)) {
                        method.instructions.set(call, new MethodInsnNode(Opcodes.INVOKESTATIC, HOOKS,
                                "requestConfigSave",
                                "(Lnet/minecraftforge/common/config/Configuration;)V", false));
                        replaced++;
                    }
                }
            }
        }
        if (replaced == 0) {
            LOG.warn("IC2Config.setValue Configuration.save calls not found");
            return bytes;
        }
        LOG.info("Patched ic2.core.platform.config.IC2Config (batched config saves)");
        return write(node);
    }

    private static byte[] transformSubIconManager(byte[] bytes) {
        ClassNode node = read(bytes);
        MethodNode method = method(node, "loadSheet",
                "(Lnet/minecraft/client/resources/IResourceManager;Ljava/lang/String;)Ljava/awt/image/BufferedImage;");
        if (method == null) {
            LOG.warn("SubIconManager.loadSheet not found");
            return bytes;
        }
        int replaced = 0;
        for (AbstractInsnNode insn : method.instructions.toArray()) {
            if (insn instanceof MethodInsnNode) {
                MethodInsnNode call = (MethodInsnNode) insn;
                if (call.getOpcode() == Opcodes.INVOKESTATIC
                        && "javax/imageio/ImageIO".equals(call.owner)
                        && "read".equals(call.name)
                        && "(Ljava/io/InputStream;)Ljava/awt/image/BufferedImage;".equals(call.desc)) {
                    method.instructions.set(call, new MethodInsnNode(Opcodes.INVOKESTATIC, HOOKS,
                            "readAndCloseImage",
                            "(Ljava/io/InputStream;)Ljava/awt/image/BufferedImage;", false));
                    replaced++;
                }
            }
        }
        if (replaced == 0) {
            LOG.warn("SubIconManager.loadSheet ImageIO.read call not found");
            return bytes;
        }
        LOG.info("Patched ic2.core.platform.textures.SubIconManager (close texture streams)");
        return write(node);
    }

    private static byte[] transformRecipeResolver(byte[] bytes) {
        ClassNode node = read(bytes);
        MethodNode resolve = method(node, "resolve", "()V");
        if (resolve == null) {
            LOG.warn("RecipeResolver.resolve not found");
            return bytes;
        }
        clearBody(resolve);
        resolve.instructions.add(new InsnNode(Opcodes.RETURN));
        LOG.info("Patched ic2.core.RecipeResolver (disabled legacy JSON resolver)");
        return write(node);
    }

    private static ClassNode read(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }

    private static byte[] write(ClassNode node) {
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        node.accept(writer);
        return writer.toByteArray();
    }

    private static MethodNode method(ClassNode node, String name, String desc) {
        for (MethodNode method : node.methods) {
            if (name.equals(method.name) && desc.equals(method.desc)) {
                return method;
            }
        }
        return null;
    }

    private static void clearBody(MethodNode method) {
        method.instructions.clear();
        method.tryCatchBlocks.clear();
        method.localVariables = null;
        method.maxStack = 0;
        method.maxLocals = 0;
    }

    private static AbstractInsnNode nextReal(AbstractInsnNode insn) {
        AbstractInsnNode next = insn.getNext();
        while (next != null && next.getOpcode() < 0) {
            next = next.getNext();
        }
        return next;
    }
}
