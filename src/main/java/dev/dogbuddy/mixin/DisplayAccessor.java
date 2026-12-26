package dev.dogbuddy.mixin;

import com.mojang.math.Transformation;
import net.minecraft.world.entity.Display;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(Display.class)
public interface DisplayAccessor {
    @Invoker("setTransformation") void dog$transform(Transformation t);
    @Invoker("setTransformationInterpolationDuration") void dog$duration(int ticks);
    @Invoker("setTransformationInterpolationDelay") void dog$delay(int ticks);
    @Invoker("setShadowRadius") void dog$shadow(float radius);
}
