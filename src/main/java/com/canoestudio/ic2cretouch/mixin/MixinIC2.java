package com.canoestudio.ic2cretouch.mixin;

import com.canoestudio.ic2cretouch.RetouchRecipeJsonHelper;
import com.google.gson.JsonObject;
import ic2.core.IC2;
import ic2.core.block.machine.recipes.managers.RecipeManager;
import ic2.core.item.recipe.AdvRecipeBase;
import net.minecraftforge.fml.common.event.FMLPreInitializationEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.io.File;

@Mixin(value = IC2.class, remap = false)
public abstract class MixinIC2 {

    @Inject(
            method = "load(Lnet/minecraftforge/fml/common/event/FMLPreInitializationEvent;)V",
            at = @At("HEAD"),
            remap = false
    )
    private void retouch$resetRecipeTracking(FMLPreInitializationEvent event, CallbackInfo ci) {
        RetouchRecipeJsonHelper.reset();
    }

    @Inject(method = "getObject", at = @At("HEAD"), cancellable = true, remap = false)
    private void retouch$readJson(File file, CallbackInfoReturnable<JsonObject> cir) {
        cir.setReturnValue(RetouchRecipeJsonHelper.readJson(file));
    }

    @Inject(method = "saveRecipeInfo", at = @At("HEAD"), cancellable = true, remap = false)
    private void retouch$saveRecipeInfo(File baseFolder, CallbackInfo ci) {
        ci.cancel();
        RetouchRecipeJsonHelper.pruneAndSaveCrafting(AdvRecipeBase.obj, new File(baseFolder, "ic2craftingRecipes.json"));
        RetouchRecipeJsonHelper.pruneAndSaveMachine(RecipeManager.obj, new File(baseFolder, "ic2machineRecipes.json"));
    }
}
