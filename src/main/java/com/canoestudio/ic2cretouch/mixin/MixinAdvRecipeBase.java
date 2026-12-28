package com.canoestudio.ic2cretouch.mixin;

import com.canoestudio.ic2cretouch.RetouchRecipeJsonHelper;
import ic2.core.item.recipe.AdvRecipeBase;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = AdvRecipeBase.class, remap = false)
public abstract class MixinAdvRecipeBase {

    @Inject(method = "registerRecipe", at = @At("RETURN"), remap = false)
    private static void retouch$trackRecipe(AdvRecipeBase recipe, CallbackInfoReturnable<AdvRecipeBase> cir) {
        if (recipe != null) {
            RetouchRecipeJsonHelper.markCraftingActive(recipe.getRecipeID());
        }
    }
}
