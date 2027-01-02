package de.tose.buchstabierbiene.mixin;

import de.tose.buchstabierbiene.ui.BeeBookBar;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.MultiLineEditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.BookEditScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(BookEditScreen.class)
public abstract class BookEditScreenMixin extends Screen {
    @Shadow private int currentPage;
    @Shadow private MultiLineEditBox page;
    @Shadow private void updateLocalCopy() {}

    @Unique
    private final BeeBookBar buchstabierbiene$bookBar = new BeeBookBar();

    protected BookEditScreenMixin(Component title) {
        super(title);
    }

    @Inject(method = "extractRenderState", at = @At("TAIL"))
    private void buchstabierbiene$renderBookHelper(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick, CallbackInfo ci) {
        if (this.page != null) {
            buchstabierbiene$bookBar.render(graphics, this.width, this.height, this.currentPage, this.page.getValue(), mouseX, mouseY);
        }
    }

    @Inject(method = "keyPressed", at = @At("HEAD"), cancellable = true)
    private void buchstabierbiene$onBookKeyPressed(KeyEvent event, CallbackInfoReturnable<Boolean> cir) {
        if (this.page != null) {
            if (buchstabierbiene$bookBar.keyPressed(event.key(), event.modifiers(), this.currentPage, this.page.getValue(), updated -> {
                this.page.setValue(updated);
                this.updateLocalCopy();
            })) {
                cir.setReturnValue(true);
            }
        }
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (this.page != null) {
            if (buchstabierbiene$bookBar.mouseClicked(event.x(), event.y(), event.button(), this.page.getValue(), updated -> {
                this.page.setValue(updated);
                this.updateLocalCopy();
            })) {
                return true;
            }
        }
        return super.mouseClicked(event, doubleClick);
    }
}
