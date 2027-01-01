package com.cancan.jeichain;

import java.util.List;

import mezz.jei.api.IModPlugin;
import mezz.jei.api.JeiPlugin;
import mezz.jei.api.gui.handlers.IGlobalGuiHandler;
import mezz.jei.api.registration.IGuiHandlerRegistration;
import mezz.jei.api.runtime.IJeiRuntime;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.resources.ResourceLocation;

@JeiPlugin
public final class JeiBridge implements IModPlugin {
    @Override
    public ResourceLocation getPluginUid() {
        return ResourceLocation.fromNamespaceAndPath("jeichain", "planner");
    }

    @Override
    public void registerGuiHandlers(IGuiHandlerRegistration registration) {
        registration.addGlobalGuiHandler(new IGlobalGuiHandler() {
            @Override
            public List<Rect2i> getGuiExtraAreas() {
                Rect2i panel = ChainClient.area(Minecraft.getInstance().screen);
                return panel == null ? List.of() : List.of(panel);
            }
        });
    }

    @Override
    public void onRuntimeAvailable(IJeiRuntime runtime) {
        ChainClient.setRuntime(runtime);
    }

    // Newer JEI 19.x releases can refresh recipes without replacing the runtime.
    public void onRuntimeRefreshed() {
        ChainClient.invalidateRecipes();
    }

    @Override
    public void onRuntimeUnavailable() {
        ChainClient.setRuntime(null);
    }
}
