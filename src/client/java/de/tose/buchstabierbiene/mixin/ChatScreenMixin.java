package de.tose.buchstabierbiene.mixin;

import de.tose.buchstabierbiene.ui.BeeChatBar;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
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

@Mixin(ChatScreen.class)
public abstract class ChatScreenMixin extends Screen {
    @Shadow
    protected EditBox input;

    @Unique
    private BeeChatBar buchstabierbiene$bar;

    protected ChatScreenMixin(Component title) {
        super(title);
    }

    @Inject(method = "init", at = @At("TAIL"))
    private void buchstabierbiene$init(CallbackInfo ci) {
        if (this.input != null) {
            this.buchstabierbiene$bar = new BeeChatBar(this, this.input);
        }
    }

    @Inject(
        method = "extractRenderState",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/client/gui/components/CommandSuggestions;extractRenderState(Lnet/minecraft/client/gui/GuiGraphicsExtractor;II)V"
        )
    )
    private void buchstabierbiene$render(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick, CallbackInfo ci) {
        if (this.buchstabierbiene$bar != null) {
            this.buchstabierbiene$bar.render(graphics, mouseX, mouseY, partialTick);
        }
    }

    @Inject(
        method = "mouseClicked",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/client/input/MouseButtonEvent;button()I"
        ),
        cancellable = true
    )
    private void buchstabierbiene$mouseClicked(MouseButtonEvent event, boolean doubleClick, CallbackInfoReturnable<Boolean> cir) {
        if (this.buchstabierbiene$bar != null && this.buchstabierbiene$bar.mouseClicked(event.x(), event.y(), event.button())) {
            cir.setReturnValue(true);
        }
    }

    @Inject(method = "keyPressed", at = @At("HEAD"), cancellable = true)
    private void buchstabierbiene$keyPressed(KeyEvent event, CallbackInfoReturnable<Boolean> cir) {
        if (this.buchstabierbiene$bar != null && this.buchstabierbiene$bar.keyPressed(event.key(), event.modifiers())) {
            cir.setReturnValue(true);
        }
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        if (this.buchstabierbiene$bar != null && this.buchstabierbiene$bar.charTyped(event.codepoint())) {
            return true;
        }
        return super.charTyped(event);
    }

    @Inject(method = "handleChatInput", at = @At("HEAD"))
    private void buchstabierbiene$handleChatInput(String message, boolean addToHistory, CallbackInfo ci) {
        if (this.buchstabierbiene$bar != null) {
            this.buchstabierbiene$bar.onMessageSent(message);
        }
    }
}
