package com.probot.mixin;

import com.probot.CombatBot;
import com.probot.TargetMenu;
import net.minecraft.client.Minecraft;
import org.lwjgl.glfw.GLFW;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
public class MinecraftMixin {
    private boolean menuWasDown;

    @Inject(method = "tick", at = @At("TAIL"))
    private void probot$tick(CallbackInfo ci) {
        Minecraft client = Minecraft.getInstance();
        long window = GLFW.glfwGetCurrentContext();

        if (window == 0) return;

        boolean menuDown = GLFW.glfwGetKey(window, GLFW.GLFW_KEY_C)
                == GLFW.GLFW_PRESS;

        if (client.player != null) {
            if (menuDown && !menuWasDown && client.screen == null) {
                client.setScreen(new TargetMenu());
            }

            if (client.screen == null) {
                CombatBot.tick(client);
            } else {
                CombatBot.stopMoving();
            }
        }

        menuWasDown = menuDown;
    }
}
