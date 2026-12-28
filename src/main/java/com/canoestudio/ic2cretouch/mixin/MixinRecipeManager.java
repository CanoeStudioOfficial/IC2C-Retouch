package com.canoestudio.ic2cretouch.mixin;

import com.canoestudio.ic2cretouch.RetouchRecipeJsonHelper;
import ic2.core.block.machine.recipes.managers.RecipeManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Set;

@Mixin(value = RecipeManager.class, remap = false)
public abstract class MixinRecipeManager {

    @Inject(method = "register", at = @At("HEAD"), remap = false)
    private static void retouch$setCurrentType(String type, String id, CallbackInfoReturnable<Boolean> cir) {
        RetouchRecipeJsonHelper.setCurrentMachineType(type);
    }

    @Inject(method = "register", at = @At("RETURN"), remap = false)
    private static void retouch$clearCurrentType(String type, String id, CallbackInfoReturnable<Boolean> cir) {
        RetouchRecipeJsonHelper.clearCurrentMachineType();
    }

    @Redirect(
            method = "register",
            at = @At(
                    value = "INVOKE",
                    target = "Lic2/core/block/machine/recipes/managers/RecipeManager;getRecipeID(Ljava/util/Set;Ljava/lang/String;I)Ljava/lang/String;"
            ),
            remap = false
    )
    private static String retouch$captureRecipeKey(Set<String> ids, String base, int index) {
        String newString = base;
        if (index > 0) {
            newString = newString + "_" + index;
        }
        if (ids.contains(newString)) {
            return retouch$captureRecipeKey(ids, base, index + 1);
        }
        ids.add(newString);
        RetouchRecipeJsonHelper.markMachineActive(newString);
        return newString;
    }
}
