
package com.example.aibotsmenu;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.UUID;

public class FreeBotEntity extends PathfinderMob {

    public enum Personality {
        BRAVE,
        CAUTIOUS,
        CURIOUS,
        AGGRESSIVE,
        FRIENDLY
    }

    public enum Profession {
        NONE,
        MINER,
        BUILDER,
        FARMER,
        WARRIOR,
        EXPLORER
    }

    private Personality personality = Personality.CURIOUS;
    private Profession profession = Profession.NONE;

    private Vec3 goal;
    private Vec3 home;

    private UUID owner;

    private String command = "";

    private int thinkCooldown;
    private int attackCooldown;
    private int commandTimer;
    private int idleTimer;

    private int food;
    private int resources;
    private int experience;

    private boolean guarding;
    private boolean following;

    public FreeBotEntity(
            EntityType<? extends PathfinderMob> type,
            Level level
    ) {
        super(type, level);

        setPersistenceRequired();

        if (!level.isClientSide) {
            setCustomName(Component.literal(
                    "Bot_" + (100 + random.nextInt(899))
            ));

            setCustomNameVisible(true);

            personality = Personality.values()[
                    random.nextInt(Personality.values().length)
            ];

            profession = Profession.values()[
                    random.nextInt(Profession.values().length)
            ];

            food = 20;
        }
    }

    public static AttributeSupplier.Builder createAttributes() {
        return PathfinderMob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 24.0D)
                .add(Attributes.MOVEMENT_SPEED, 0.28D)
                .add(Attributes.ATTACK_DAMAGE, 3.0D)
                .add(Attributes.FOLLOW_RANGE, 32.0D)
                .add(Attributes.ARMOR, 2.0D);
    }

    public Personality getPersonality() {
        return personality;
    }

    public Profession getProfession() {
        return profession;
    }

    public int getFood() {
        return food;
    }

    public int getResources() {
        return resources;
    }

    public void setOwner(ServerPlayer player) {
        owner = player.getUUID();
    }

    public void setProfession(Profession profession) {
        this.profession = profession;
    }

    // =====================================
    // COMMAND SYSTEM
    // =====================================

    public void giveCommand(String text, ServerPlayer player) {
        command = text.toLowerCase();
        commandTimer = 6000;

        owner = player.getUUID();

        if (command.contains("стоп")) {
            getNavigation().stop();
            goal = null;
            following = false;
            guarding = false;
        }

        if (command.contains("слідуй")
                || command.contains("за мною")) {
            following = true;
            guarding = false;
        }

        if (command.contains("захищай")) {
            following = false;
            guarding = true;
            home = position();
        }

        if (command.contains("додому")) {
            following = false;
            guarding = false;

            if (home != null) {
                goal = home;
            }
        }

        if (command.contains("атакуй")) {
            personality = Personality.AGGRESSIVE;
        }

        if (command.contains("обережно")) {
            personality = Personality.CAUTIOUS;
        }

        if (command.contains("добувай")) {
            profession = Profession.MINER;
        }

        if (command.contains("будуй")) {
            profession = Profession.BUILDER;
        }

        if (command.contains("досліджуй")) {
            profession = Profession.EXPLORER;
        }
    }

    // =====================================
    // SAVE BOT MEMORY
    // =====================================

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);

        tag.putString("Personality", personality.name());
        tag.putString("Profession", profession.name());

        tag.putString("Command", command);

        tag.putInt("CommandTimer", commandTimer);
        tag.putInt("Food", food);
        tag.putInt("Resources", resources);
        tag.putInt("Experience", experience);

        tag.putBoolean("Guarding", guarding);
        tag.putBoolean("Following", following);

        if (owner != null) {
            tag.putUUID("Owner", owner);
        }

        if (home != null) {
            tag.putDouble("HomeX", home.x);
            tag.putDouble("HomeY", home.y);
            tag.putDouble("HomeZ", home.z);
            tag.putBoolean("HasHome", true);
        }
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);

        try {
            personality = Personality.valueOf(
                    tag.getString("Personality")
            );
        } catch (IllegalArgumentException ignored) {
            personality = Personality.CURIOUS;
        }

        try {
            profession = Profession.valueOf(
                    tag.getString("Profession")
            );
        } catch (IllegalArgumentException ignored) {
            profession = Profession.NONE;
        }

        command = tag.getString("Command");

        commandTimer = tag.getInt("CommandTimer");

        food = tag.getInt("Food");
        resources = tag.getInt("Resources");
        experience = tag.getInt("Experience");

        guarding = tag.getBoolean("Guarding");
        following = tag.getBoolean("Following");

        if (tag.hasUUID("Owner")) {
            owner = tag.getUUID("Owner");
        }

        if (tag.getBoolean("HasHome")) {
            home = new Vec3(
                    tag.getDouble("HomeX"),
                    tag.getDouble("HomeY"),
                    tag.getDouble("HomeZ")
            );
        }
    }

    // =====================================
    // AI THINKING
    // =====================================

    @Override
    public void tick() {
        super.tick();

        if (level().isClientSide) {
            return;
        }

        if (thinkCooldown > 0) {
            thinkCooldown--;
        }

        if (attackCooldown > 0) {
            attackCooldown--;
        }

        if (commandTimer > 0) {
            commandTimer--;
        } else {
            command = "";
        }

        if (thinkCooldown > 0) {
            return;
        }

        thinkCooldown = 10 + random.nextInt(10);

        think();
    }

    private void think() {

        if (food > 0 && tickCount % 1200 == 0) {
            food--;
        }

        Monster enemy = findEnemy();

        if (enemy != null) {
            fight(enemy);
            return;
        }

        if (following) {
            followOwner();
            return;
        }

        if (guarding && home != null) {
            if (distanceToSqr(home) > 100) {
                moveTo(home);
            }

            return;
        }

        if (goal == null
                || distanceToSqr(goal) < 4
                || idleTimer <= 0) {

            chooseGoal();

            idleTimer = 60 + random.nextInt(100);
        } else {
            idleTimer--;
        }

        if (goal != null) {
            moveTo(goal);
        }
    }

    // =====================================
    // FOLLOW OWNER
    // =====================================

    private void followOwner() {

        ServerPlayer player = findOwner();

        if (player == null) {
            return;
        }

        if (distanceTo(player) > 4) {
            moveTo(player.position());
        } else {
            getNavigation().stop();
        }
    }

    private ServerPlayer findOwner() {

        if (owner == null
                || !(level() instanceof ServerLevel serverLevel)) {
            return null;
        }

        return serverLevel.getServer()
                .getPlayerList()
                .getPlayer(owner);
    }

    // =====================================
    // COMBAT
    // =====================================

    private void fight(Monster enemy) {

        double distance = distanceTo(enemy);

        if (personality == Personality.CAUTIOUS
                && getHealth() < getMaxHealth() * 0.5F) {

            Vec3 away = position()
                    .subtract(enemy.position())
                    .normalize();

            moveTo(position().add(away.scale(8)));

            return;
        }

        getLookControl().setLookAt(enemy);

        if (distance <= 2.5D) {

            getNavigation().stop();

            if (attackCooldown <= 0) {

                doHurtTarget(enemy);

                attackCooldown = 20;
            }

        } else {

            moveTo(enemy.position());
        }
    }

    private Monster findEnemy() {

        List<Monster> enemies =
                level().getEntitiesOfClass(
                        Monster.class,
                        getBoundingBox().inflate(16),
                        Monster::isAlive
                );

        Monster closest = null;

        double closestDistance = Double.MAX_VALUE;

        for (Monster enemy : enemies) {

            double distance = distanceToSqr(enemy);

            if (distance < closestDistance
                    && hasLineOfSight(enemy)) {

                closest = enemy;
                closestDistance = distance;
            }
        }

        return closest;
    }

    // =====================================
    // EXPLORATION
    // =====================================

    private void chooseGoal() {

        if (home == null) {
            home = position();
        }

        for (int i = 0; i < 10; i++) {

            double angle =
                    random.nextDouble() * Math.PI * 2;

            double distance =
                    5 + random.nextDouble() * 12;

            int x = Mth.floor(
                    getX() + Math.cos(angle) * distance
            );

            int z = Mth.floor(
                    getZ() + Math.sin(angle) * distance
            );

            BlockPos column = new BlockPos(
                    x,
                    Mth.floor(getY()),
                    z
            );

            if (!level().hasChunkAt(column)) {
                continue;
            }

            int y = level().getHeight(
                    Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                    x,
                    z
            );

            BlockPos pos = new BlockPos(x, y, z);

            if (isSafe(pos)) {
                goal = Vec3.atBottomCenterOf(pos);
                return;
            }
        }

        goal = home;
    }

    private boolean isSafe(BlockPos pos) {

        BlockPos floor = pos.below();

        BlockState floorState =
                level().getBlockState(floor);

        BlockState feet =
                level().getBlockState(pos);

        BlockState head =
                level().getBlockState(pos.above());

        return floorState.isSolidRender(level(), floor)
                && feet.getCollisionShape(level(), pos).isEmpty()
                && head.getCollisionShape(
                        level(), pos.above()
                ).isEmpty()
                && feet.getFluidState().isEmpty()
                && head.getFluidState().isEmpty();
    }

    // =====================================
    // MOVEMENT
    // =====================================

    private void moveTo(Vec3 destination) {

        if (destination == null) {
            return;
        }

        double speed = getAttributeValue(
                Attributes.MOVEMENT_SPEED
        );

        if (personality == Personality.BRAVE) {
            speed *= 1.1;
        }

        if (personality == Personality.CAUTIOUS) {
            speed *= 0.9;
        }

        getNavigation().moveTo(
                destination.x,
                destination.y,
                destination.z,
                speed
        );

        getLookControl().setLookAt(
                destination.x,
                destination.y,
                destination.z
        );
    }
}

package com.example.aibotsmenu;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.EntityAttributeCreationEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.simple.SimpleChannel;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;
import net.minecraft.util.Mth;

import java.util.List;
import java.util.function.Supplier;

@Mod(AiBotsMenuMod.MOD_ID)
public class AiBotsMenuMod {

    public static final String MOD_ID = "aibotsmenu";
    private static final String PROTOCOL = "1";

    public static final SimpleChannel CHANNEL =
            NetworkRegistry.newSimpleChannel(
                    new ResourceLocation(MOD_ID, "main"),
                    () -> PROTOCOL,
                    PROTOCOL::equals,
                    PROTOCOL::equals
            );

    public static final DeferredRegister<EntityType<?>> ENTITIES =
            DeferredRegister.create(
                    ForgeRegistries.ENTITY_TYPES,
                    MOD_ID
            );

    public static final RegistryObject<EntityType<FreeBotEntity>> FREE_BOT =
            ENTITIES.register("free_bot", () ->
                    EntityType.Builder.of(
                            FreeBotEntity::new,
                            MobCategory.CREATURE
                    )
                    .sized(0.6F, 1.8F)
                    .build(MOD_ID + ":free_bot")
            );

    public AiBotsMenuMod() {
        IEventBus bus =
                FMLJavaModLoadingContext.get().getModEventBus();

        ENTITIES.register(bus);

        bus.addListener(this::registerAttributes);

        CHANNEL.registerMessage(
                0,
                MenuActionPacket.class,
                MenuActionPacket::encode,
                MenuActionPacket::decode,
                MenuActionPacket::handle
        );

        MinecraftForge.EVENT_BUS.register(this);
    }

    private void registerAttributes(EntityAttributeCreationEvent event) {
        event.put(
                FREE_BOT.get(),
                FreeBotEntity.createAttributes().build()
        );
    }

    public static class MenuActionPacket {

        private final int mode;
        private final int amount;

        public MenuActionPacket(int mode, int amount) {
            this.mode = mode;
            this.amount = amount;
        }

        public static void encode(
                MenuActionPacket msg,
                FriendlyByteBuf buf
        ) {
            buf.writeInt(msg.mode);
            buf.writeInt(msg.amount);
        }

        public static MenuActionPacket decode(
                FriendlyByteBuf buf
        ) {
            return new MenuActionPacket(
                    buf.readInt(),
                    buf.readInt()
            );
        }

        public static void handle(
                MenuActionPacket msg,
                Supplier<NetworkEvent.Context> ctx
        ) {

            ctx.get().enqueueWork(() -> {

                ServerPlayer player = ctx.get().getSender();

                if (player == null) {
                    return;
                }

                var level = player.serverLevel();

                AABB area = player.getBoundingBox().inflate(64);

                if (msg.mode == 1) {

                    int amount = Mth.clamp(
                            msg.amount, 1, 20
                    );

                    for (int i = 0; i < amount; i++) {

                        FreeBotEntity bot =
                                FREE_BOT.get().create(level);

                        if (bot == null) {
                            continue;
                        }

                        bot.moveTo(
                                player.getX() + (i % 5) * 1.5,
                                player.getY(),
                                player.getZ() + (i / 5) * 1.5,
                                0,
                                0
                        );

                        bot.setOwner(player);

                        level.addFreshEntity(bot);
                    }

                    player.sendSystemMessage(
                            Component.literal(
                                    "Створено ботів: " + amount
                            )
                    );
                }

                else if (msg.mode == 2) {

                    List<FreeBotEntity> bots =
                            level.getEntitiesOfClass(
                                    FreeBotEntity.class,
                                    area
                            );

                    if (bots.isEmpty()) {
                        player.sendSystemMessage(
                                Component.literal("Ботів немає")
                        );
                        return;
                    }

                    for (FreeBotEntity bot : bots) {
                        bot.giveCommand(
                                "слідуй за мною",
                                player
                        );
                    }

                    player.sendSystemMessage(
                            Component.literal(
                                    "Боти отримали наказ слідувати"
                            )
                    );
                }

                else if (msg.mode == 3) {

                    List<FreeBotEntity> bots =
                            level.getEntitiesOfClass(
                                    FreeBotEntity.class,
                                    area
                            );

                    int count = bots.size();

                    for (FreeBotEntity bot : bots) {
                        bot.discard();
                    }

                    player.sendSystemMessage(
                            Component.literal(
                                    "Видалено ботів: " + count
                            )
                    );
                }
            });

            ctx.get().setPacketHandled(true);
        }
    }
}
