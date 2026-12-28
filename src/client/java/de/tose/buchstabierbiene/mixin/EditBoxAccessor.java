package de.tose.buchstabierbiene.mixin;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.components.EditBox;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(EditBox.class)
public interface EditBoxAccessor {
    @Accessor("font")
    Font buchstabierbiene$font();

    @Accessor("displayPos")
    int buchstabierbiene$displayPos();

    @Accessor("textX")
    int buchstabierbiene$textX();

    @Accessor("textY")
    int buchstabierbiene$textY();
}
