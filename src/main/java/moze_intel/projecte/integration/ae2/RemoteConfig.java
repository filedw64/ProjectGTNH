package moze_intel.projecte.integration.ae2;

import java.io.File;

import net.minecraftforge.common.config.Configuration;

/** Wireless-access settings, read once in preInit so no tick path ever touches the config file. */
public final class RemoteConfig {
    private static final String CATEGORY = "wireless";
    private static boolean chunkLoading;

    private RemoteConfig() {}

    public static void init(File file) {
        Configuration config = new Configuration(file);
        config.load();
        chunkLoading = config.getBoolean("chunkLoading", CATEGORY, false,
                "Keep the chunk of every wireless access block and of its bound targets loaded with Forge chunk"
                        + " tickets. Default false: a link is only rebuilt while both chunks happen to be loaded.");
        if (config.hasChanged()) config.save();
    }

    public static boolean chunkLoading() {
        return chunkLoading;
    }
}
