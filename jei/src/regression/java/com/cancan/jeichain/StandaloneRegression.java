package com.cancan.jeichain;

import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.jar.JarFile;

import mezz.jei.api.IModPlugin;
import mezz.jei.api.JeiPlugin;
import mezz.jei.api.registration.IGuiHandlerRegistration;
import mezz.jei.api.runtime.IJeiRuntime;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.ClassNode;

/** Check the actual distributable against the JEI runtime, with no EMI on the classpath. */
public final class StandaloneRegression {
    public static void main(String[] args) throws Exception {
        var loader = StandaloneRegression.class.getClassLoader();
        if (loader.getResource("dev/emi/emi/api/EmiApi.class") != null) throw new AssertionError("EMI present");
        var path = Path.of(JeiBridge.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        try (var jar = new JarFile(path.toFile())) {
            for (var entry : jar.stream().filter(e -> e.getName().endsWith(".class")).toList()) {
                String name = entry.getName().replace('/', '.').replaceFirst("[.]class$", "");
                Class<?> type = Class.forName(name, false, loader);
                type.getDeclaredFields();
                type.getDeclaredMethods();
            }
            if (jar.getEntry("META-INF/neoforge.mods.toml") == null) throw new AssertionError("Missing metadata");
        }
        // @JeiPlugin is retained in bytecode, not exposed by reflection.
        var bridge = new ClassNode();
        new ClassReader(JeiBridge.class.getName()).accept(bridge, ClassReader.SKIP_CODE);
        if (bridge.invisibleAnnotations == null || bridge.invisibleAnnotations.stream()
                .noneMatch(a -> Type.getDescriptor(JeiPlugin.class).equals(a.desc)))
            throw new AssertionError("Missing JEI plugin");
        IModPlugin plugin = new JeiBridge();
        if (!plugin.getPluginUid().toString().equals("jeichain:planner")) throw new AssertionError("Plugin UID");
        boolean[] registered = {false};
        plugin.registerGuiHandlers((IGuiHandlerRegistration) Proxy.newProxyInstance(loader,
                new Class<?>[]{IGuiHandlerRegistration.class}, (proxy, method, params) -> {
                    if (method.getName().equals("addGlobalGuiHandler")) registered[0] = true;
                    return null;
                }));
        if (!registered[0]) throw new AssertionError("Missing GUI exclusion handler");
        plugin.onRuntimeAvailable((IJeiRuntime) Proxy.newProxyInstance(loader, new Class<?>[]{IJeiRuntime.class},
                (proxy, method, params) -> { throw new AssertionError("Premature runtime access"); }));
        plugin.onRuntimeUnavailable();
        System.out.println("JEI plugin load, GUI registration and lifecycle passed without EMI");
    }
}
