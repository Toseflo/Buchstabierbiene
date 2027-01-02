package de.tose.buchstabierbiene.mixin;

import de.tose.buchstabierbiene.ui.BeeAnvilBar;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.AnvilScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(AbstractContainerScreen.class)
public abstract class AbstractContainerScreenMixin<T extends AbstractContainerMenu> extends Screen {
    @Shadow protected int topPos;
    @Shadow @Final protected T menu;

    @Unique
    private BeeAnvilBar buchstabierbiene$anvilBar;

    protected AbstractContainerScreenMixin(Component title) {
        super(title);
    }

    @Unique
    private BeeAnvilBar buchstabierbiene$getAnvilBar() {
        if (buchstabierbiene$anvilBar == null) {
            buchstabierbiene$anvilBar = new BeeAnvilBar();
        }
        return buchstabierbiene$anvilBar;
    }

    @Inject(method = "extractRenderState", at = @At("TAIL"))
    private void buchstabierbiene$renderAnvilHelper(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick, CallbackInfo ci) {
        if (!((Object) this instanceof AnvilScreen)) return;
        EditBox nameBox = ((AnvilScreenAccessor) (Object) this).buchstabierbiene$getNameBox();
        if (nameBox == null) return;

        ItemStack slot0 = this.menu.slots.isEmpty() ? ItemStack.EMPTY : this.menu.getSlot(0).getItem();
        boolean hasItem = !slot0.isEmpty();
        String defaultName = hasItem ? slot0.getHoverName().getString() : "";
        buchstabierbiene$getAnvilBar().render(graphics, this.width, this.topPos, hasItem, defaultName, nameBox.getValue(), mouseX, mouseY);
    }

    @Inject(method = "keyPressed", at = @At("HEAD"), cancellable = true)
    private void buchstabierbiene$onAnvilKeyPressed(KeyEvent event, CallbackInfoReturnable<Boolean> cir) {
        if (!((Object) this instanceof AnvilScreen)) return;
        EditBox nameBox = ((AnvilScreenAccessor) (Object) this).buchstabierbiene$getNameBox();
        if (nameBox == null || !nameBox.isFocused()) return;

        if (buchstabierbiene$getAnvilBar().keyPressed(event.key(), event.modifiers(), nameBox.getValue(), nameBox::setValue)) {
            cir.setReturnValue(true);
        }
    }

    @Inject(method = "mouseClicked", at = @At("HEAD"), cancellable = true)
    private void buchstabierbiene$onAnvilMouseClicked(MouseButtonEvent event, boolean doubleClick, CallbackInfoReturnable<Boolean> cir) {
        if (!((Object) this instanceof AnvilScreen)) return;
        EditBox nameBox = ((AnvilScreenAccessor) (Object) this).buchstabierbiene$getNameBox();
        if (nameBox == null) return;

        if (buchstabierbiene$getAnvilBar().mouseClicked(event.x(), event.y(), event.button(), nameBox.getValue(), nameBox::setValue)) {
            cir.setReturnValue(true);
        }
    }
}
