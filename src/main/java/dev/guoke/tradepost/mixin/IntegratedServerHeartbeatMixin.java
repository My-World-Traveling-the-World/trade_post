package dev.guoke.tradepost.mixin;

import dev.guoke.tradepost.mc.TickWatch;
import net.minecraft.class_1132;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 单机暂停时集成服务器仍在轮询，但会提前返回，跳过 Fabric 的 END_SERVER_TICK。 */
@Mixin(class_1132.class)
abstract class IntegratedServerHeartbeatMixin {
    @Shadow private boolean field_5524;

    @Inject(method = "method_3748", at = @At("RETURN"))
    private void tradepost$pausedTickCompleted(CallbackInfo ci) {
        if (field_5524) TickWatch.beat();
    }
}
