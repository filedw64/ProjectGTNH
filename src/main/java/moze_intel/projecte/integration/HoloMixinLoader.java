package moze_intel.projecte.integration;

import java.net.MalformedURLException;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;

import com.gtnewhorizon.gtnhmixins.ILateMixinLoader;
import com.gtnewhorizon.gtnhmixins.LateMixin;

import cpw.mods.fml.common.Loader;
import cpw.mods.fml.common.ModContainer;
import cpw.mods.fml.common.ModClassLoader;

@LateMixin
public final class HoloMixinLoader implements ILateMixinLoader {

    @Override
    public String getMixinConfig() {
        return "mixins.ProjectE.holo.json";
    }

    @Override
    public List<String> getMixins(Set<String> loadedMods) {
        if (!loadedMods.contains("holoinventory")) return Collections.emptyList();

        // FML adds a normal mod's jar as it constructs that mod. Make Holo's targets visible before Mixin prepares them.
        final Loader loader = Loader.instance();
        final ModContainer holo = loader.getIndexedModList().get("holoinventory");
        try {
            ((ModClassLoader) loader.getModClassLoader()).addFile(holo.getSource());
        } catch (MalformedURLException e) {
            throw new IllegalStateException("Could not make Holo Inventory available to Mixin", e);
        }

        return loadedMods.contains("gregtech")
            ? Arrays.asList("PeHoloGlassesMixin", "PeHoloInventoryDecoderMixin", "PeHoloFluidHandlerMixin")
            : Collections.singletonList("PeHoloGlassesMixin");
    }
}
