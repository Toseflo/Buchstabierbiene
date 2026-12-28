package de.tose.buchstabierbiene.mixin;

import de.tose.buchstabierbiene.ui.BeeSignBar;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractSignEditScreen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(AbstractSignEditScreen.class)
public abstract class AbstractSignEditScreenMixin extends Screen {
    @Shadow @Final private String[] messages;
    @Shadow private int line;
    @Shadow private void setMessage(String message) {}

    @Unique
    private final BeeSignBar buchstabierbiene$signBar = new BeeSignBar();

    protected AbstractSignEditScreenMixin(Component title) {
        super(title);
    }

    @Inject(method = "extractRenderState", at = @At("TAIL"))
    private void buchstabierbiene$renderSignHelper(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick, CallbackInfo ci) {
        if (messages != null && line >= 0 && line < messages.length) {
            buchstabierbiene$signBar.render(graphics, this.width, this.height, line, messages[line], mouseX, mouseY);
        }
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (messages != null && line >= 0 && line < messages.length) {
            if (buchstabierbiene$signBar.mouseClicked(event.x(), event.y(), event.button(), messages[line], this::setMessage)) {
                return true;
            }
        }
        return super.mouseClicked(event, doubleClick);
    }
}
