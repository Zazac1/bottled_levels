package fr.zazac1.bottledlevels;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

@Mod(BottledLevelsMod.MODID)
public final class BottledLevelsMod {
    public static final String MODID = "bottled_levels";
    public static final ResourceLocation XP_BOTTLE_ID = new ResourceLocation(MODID, "xp_bottle");
    private static final DeferredRegister<Item> ITEMS = DeferredRegister.create(ForgeRegistries.ITEMS, MODID);
    public static final RegistryObject<Item> XP_BOTTLE = ITEMS.register("xp_bottle", () -> new XpBottleItem(
            new Item.Properties().stacksTo(64).tab(CreativeModeTab.TAB_MISC)));

    /**
     * Forge 1.20.1 instantiates @Mod entry points with a no-argument
     * constructor. The mod event bus is obtained from the loading context;
     * constructor injection is a NeoForge API and causes Forge to reject the
     * mod before either client or dedicated server can start.
     */
    public BottledLevelsMod() {
        IEventBus modBus = FMLJavaModLoadingContext.get().getModEventBus();
        ITEMS.register(modBus);
        BottledLevelsCommands.register();
    }
}
