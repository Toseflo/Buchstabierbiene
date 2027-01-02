package de.tose.buchstabierbiene.mixin;

import de.tose.buchstabierbiene.ui.BeeSignBar;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractSignEditScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import org.joml.Vector2f;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(AbstractSignEditScreen.class)
public abstract class AbstractSignEditScreenMixin extends Screen {
    @Shadow @Final protected SignBlockEntity sign;
    @Shadow @Final private String[] messages;
    @Shadow private int line;
    @Shadow private void setMessage(String message) {}

    @Unique
    private final BeeSignBar buchstabierbiene$signBar = new BeeSignBar();

    protected AbstractSignEditScreenMixin(Component title) {
        super(title);
    }

    @Inject(method = "extractSignText", at = @At("TAIL"))
    private void buchstabierbiene$renderSignUnderlines(GuiGraphicsExtractor graphics, Vector2f cursorPos, CallbackInfo ci) {
        if (messages != null && sign != null) {
            buchstabierbiene$signBar.renderUnderlines(graphics, this.font, this.line, this.messages, this.sign.getTextLineHeight());
        }
    }

    @Inject(method = "extractRenderState", at = @At("TAIL"))
    private void buchstabierbiene$renderSignHelper(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick, CallbackInfo ci) {
        if (messages != null) {
            buchstabierbiene$signBar.render(graphics, this.width, this.height, this.line, this.messages, mouseX, mouseY);
        }
    }

    @Inject(method = "keyPressed", at = @At("HEAD"), cancellable = true)
    private void buchstabierbiene$onSignKeyPressed(KeyEvent event, CallbackInfoReturnable<Boolean> cir) {
        if (messages != null) {
            if (buchstabierbiene$signBar.keyPressed(event.key(), event.modifiers(), this.line, this.messages, (targetLine, updated) -> {
                int prev = this.line;
                this.line = targetLine;
                this.setMessage(updated);
                this.line = prev;
            })) {
                cir.setReturnValue(true);
            }
        }
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (messages != null) {
            if (buchstabierbiene$signBar.mouseClicked(event.x(), event.y(), event.button(), this.messages, (targetLine, updated) -> {
                int prev = this.line;
                this.line = targetLine;
                this.setMessage(updated);
                this.line = prev;
            })) {
                return true;
            }
        }
        return super.mouseClicked(event, doubleClick);
    }
}
