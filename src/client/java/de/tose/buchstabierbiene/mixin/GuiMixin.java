package de.tose.buchstabierbiene.mixin;

import de.tose.buchstabierbiene.ui.BeePraiseToast;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Renders Buchstabierbiene's celebration toast at the very tail of Gui.extractRenderState
 * (high Mixin priority 2500 + fresh top stratum) so it appears crisply in front of F3
 * and HUD overlay mods like MiniHUD.
 */
@Mixin(value = Gui.class, priority = 2500)
public abstract class GuiMixin {
    @Shadow
    @Final
    private Minecraft minecraft;

    @Shadow
    @Final
    private GuiRenderState guiRenderState;

    @Inject(method = "extractRenderState", at = @At("TAIL"))
    private void buchstabierbiene$renderPraiseToastAtTop(
        DeltaTracker deltaTracker,
        boolean renderHud,
        boolean renderToasts,
        CallbackInfo ci
    ) {
        if (!renderToasts || !BeePraiseToast.hasActiveOrQueued()) return;
        GuiGraphicsExtractor graphics = new GuiGraphicsExtractor(this.minecraft, this.guiRenderState, 0, 0);
        BeePraiseToast.renderOverlay(graphics);
    }
}
