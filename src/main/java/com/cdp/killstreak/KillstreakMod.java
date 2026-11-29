package com.cdp.killstreak;

import com.phasetranscrystal.fpsmatch.common.item.FPSMCreativeModeTabRegister;
import com.tacz.guns.api.item.builder.AmmoItemBuilder;
import com.tacz.guns.init.ModCreativeTabs;
import net.minecraft.commands.Commands;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.EntityAttributeCreationEvent;
import net.minecraftforge.event.BuildCreativeModeTabContentsEvent;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

@Mod(KillstreakMod.ID)
public final class KillstreakMod {
    public static final String ID = "cdp_killstreak";
    private static final DeferredRegister<EntityType<?>> ENTITIES = DeferredRegister.create(ForgeRegistries.ENTITY_TYPES, ID);
    private static final DeferredRegister<Item> ITEMS = DeferredRegister.create(ForgeRegistries.ITEMS, ID);
    static final RegistryObject<Item> CONFIG_TOOL = ITEMS.register("config_tool", RewardConfigTool::new);
    static final RegistryObject<EntityType<CarePackageEntity>> CARE_MARKER = careEntity("care_marker", .23f, .27f, 8);
    static final RegistryObject<EntityType<CarePackageEntity>> CARE_CARRIER = careEntity("care_carrier", 3f, 2f, 12);
    static final RegistryObject<EntityType<CarePackageEntity>> CARE_CRATE = careEntity("care_crate", 1.65f, 1.85f, 10);
    static final RegistryObject<EntityType<BombDrone>> DRONE = ENTITIES.register("bomb_drone", () ->
            EntityType.Builder.<BombDrone>of(BombDrone::new, MobCategory.MISC).sized(0.67f, 0.3f)
                    .noSave().clientTrackingRange(12).updateInterval(1).build(ID + ":bomb_drone"));
    static final RegistryObject<EntityType<BombDrone>> ATTACK_DRONE = ENTITIES.register("attack_drone", () ->
            EntityType.Builder.<BombDrone>of(BombDrone::new, MobCategory.MISC).sized(0.67f, 0.34f)
                    .noSave().clientTrackingRange(12).updateInterval(1).build(ID + ":attack_drone"));
    static final RegistryObject<EntityType<BombDrone>> ROVER = ENTITIES.register("rover", () ->
            EntityType.Builder.<BombDrone>of(BombDrone::new, MobCategory.MISC).sized(1.27f, RoverMotion.MODEL_HEIGHT)
                    .noSave().clientTrackingRange(12).updateInterval(1).build(ID + ":rover"));
    static final RegistryObject<EntityType<SupportAircraft>> STRIKE_JET = ENTITIES.register("strike_jet", () ->
            EntityType.Builder.<SupportAircraft>of(SupportAircraft::new, MobCategory.MISC).sized(2.4f, 1.1f)
                    .noSave().clientTrackingRange(16).updateInterval(1).build(ID + ":strike_jet"));
    static final RegistryObject<EntityType<SupportAircraft>> STRIKE_BOMB = ENTITIES.register("strike_bomb", () ->
            EntityType.Builder.<SupportAircraft>of(SupportAircraft::new, MobCategory.MISC).sized(.22f, .55f)
                    .noSave().clientTrackingRange(12).updateInterval(1).build(ID + ":strike_bomb"));
    static final RegistryObject<EntityType<UavAircraft>> UAV = ENTITIES.register("uav", () ->
            EntityType.Builder.<UavAircraft>of(UavAircraft::new, MobCategory.MISC).sized(1.6f, 0.64f)
                    .noSave().clientTrackingRange(12).updateInterval(2).build(ID + ":uav"));
    static final RegistryObject<EntityType<AirToGroundMissile>> MISSILE = ENTITIES.register("air_to_ground_missile", () ->
            EntityType.Builder.<AirToGroundMissile>of(AirToGroundMissile::new, MobCategory.MISC).sized(0.32f, 0.32f)
                    .noSave().clientTrackingRange(12).updateInterval(1).build(ID + ":air_to_ground_missile"));
    static final RegistryObject<EntityType<SupportAircraft>> HELICOPTER = ENTITIES.register("attack_helicopter", () ->
            EntityType.Builder.<SupportAircraft>of(SupportAircraft::new, MobCategory.MISC).sized(3.0f, 1.38f)
                    .noSave().clientTrackingRange(14).updateInterval(1).build(ID + ":attack_helicopter"));
    static final RegistryObject<EntityType<SupportAircraft>> GUNSHIP = ENTITIES.register("gunship", () ->
            EntityType.Builder.<SupportAircraft>of(SupportAircraft::new, MobCategory.MISC).sized(5.4f, 1.65f)
                    .noSave().clientTrackingRange(16).updateInterval(1).build(ID + ":gunship"));

    public KillstreakMod() {
        var bus = FMLJavaModLoadingContext.get().getModEventBus();
        bus.addListener(KillstreakConfig::loaded);
        bus.addListener(KillstreakConfig::unloaded);
        ENTITIES.register(bus);
        ITEMS.register(bus);
        RewardSounds.REGISTER.register(bus);
        bus.addListener(KillstreakMod::attributes);
        bus.addListener(KillstreakMod::creativeTab);
        MinecraftForge.EVENT_BUS.addListener(KillstreakMod::commands);
        if (ModList.get().isLoaded("tacz")) TaczInputGuard.register();
        ModLoadingContext.get().registerConfig(ModConfig.Type.SERVER, KillstreakConfig.SPEC);
        StreakNetwork.register();
    }

    static ResourceLocation id(String path) { return new ResourceLocation(ID, path); }

    private static RegistryObject<EntityType<CarePackageEntity>> careEntity(String name, float width, float height, int tracking) {
        return ENTITIES.register(name, () -> EntityType.Builder.<CarePackageEntity>of(CarePackageEntity::new, MobCategory.MISC)
                .sized(width, height).noSave().clientTrackingRange(tracking).updateInterval(1).build(ID + ":" + name));
    }

    private static void attributes(EntityAttributeCreationEvent event) {
        event.put(DRONE.get(), BombDrone.attributes().build());
        event.put(ATTACK_DRONE.get(), BombDrone.attributes().build());
        event.put(ROVER.get(), BombDrone.attributes().build());
        event.put(STRIKE_JET.get(), SupportAircraft.attributes(1).build());
        event.put(STRIKE_BOMB.get(), SupportAircraft.attributes(1).build());
        event.put(UAV.get(), UavAircraft.attributes().build());
        event.put(MISSILE.get(), AirToGroundMissile.attributes().build());
        event.put(HELICOPTER.get(), SupportAircraft.attributes(54).build());
        event.put(GUNSHIP.get(), SupportAircraft.attributes(90).build());
    }

    private static void creativeTab(BuildCreativeModeTabContentsEvent event) {
        if (FPSMCreativeModeTabRegister.CODPATTERN_TOOLS_AND_ITEMS_KEY.equals(event.getTabKey())) event.accept(CONFIG_TOOL.get());
        // TaCZ lists every ammo index here, including the gunship's render-only ammo.
        if (ModList.get().isLoaded("tacz") && event.getTab() == ModCreativeTabs.AMMO_TAB.get()) {
            event.getEntries().remove(AmmoItemBuilder.create().setId(AircraftWeapons.GUNSHIP_ROUND_AMMO).build());
            event.getEntries().remove(AmmoItemBuilder.create().setId(AircraftWeapons.GUNSHIP_SHELL_AMMO).build());
        }
    }

    private static void commands(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("cdpkillstreak").requires(source -> source.hasPermission(2))
                .then(Commands.literal("tool").executes(context -> {
                    var player = context.getSource().getPlayerOrException();
                    var stack = new ItemStack(CONFIG_TOOL.get());
                    if (!player.getInventory().add(stack)) player.drop(stack, false);
                    return 1;
                })));
    }
}
