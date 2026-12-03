package com.example.aibotsmenu;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.entity.HumanoidMobRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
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

import org.lwjgl.glfw.GLFW;

import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Supplier;

@Mod(AiBotsMenuMod.MOD_ID)
public class AiBotsMenuMod {

    public static final String MOD_ID = "aibotsmenu";
    private static final String PROTOCOL = "1";

    public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            new ResourceLocation(MOD_ID, "main"),
            () -> PROTOCOL,
            PROTOCOL::equals,
            PROTOCOL::equals
    );

    public static final DeferredRegister<EntityType<?>> ENTITIES =
            DeferredRegister.create(ForgeRegistries.ENTITY_TYPES, MOD_ID);

    public static final RegistryObject<EntityType<FreeBotEntity>> FREE_BOT =
            ENTITIES.register("free_bot", () -> EntityType.Builder
                    .of(FreeBotEntity::new, MobCategory.CREATURE)
                    .sized(0.6f, 1.8f)
                    .build(new ResourceLocation(MOD_ID, "free_bot").toString()));

    public AiBotsMenuMod() {
        IEventBus bus = FMLJavaModLoadingContext.get().getModEventBus();

        ENTITIES.register(bus);
        bus.addListener(this::onAttributes);

        CHANNEL.registerMessage(
                0,
                MenuActionPacket.class,
                MenuActionPacket::encode,
                MenuActionPacket::decode,
                MenuActionPacket::handle
        );

        MinecraftForge.EVENT_BUS.register(this);
    }

    private void onAttributes(EntityAttributeCreationEvent event) {
        event.put(FREE_BOT.get(), FreeBotEntity.createAttributes().build());
    }

    public enum Style {
        FREE("Вільний", 1.0f),
        AGGRESSIVE("Агресивний", 1.15f),
        CAUTIOUS("Обережний", 0.9f);

        public final String title;
        public final float speedMult;

        Style(String title, float speedMult) {
            this.title = title;
            this.speedMult = speedMult;
        }

        public Style next() {
            Style[] all = values();
            return all[(this.ordinal() + 1) % all.length];
        }
    }

    public static class FreeBotEntity extends PathfinderMob {

        private Style style = Style.FREE;
        private Vec3 goalPos = null;
        private int moveTimer = 0;
        private int pauseTimer = 0;

        public FreeBotEntity(EntityType<? extends PathfinderMob> type, Level level) {
            super(type, level);

            if (!level.isClientSide) {
                this.setCustomName(Component.literal(
                        "Bot_" + ThreadLocalRandom.current().nextInt(10, 99)
                ));
                this.setCustomNameVisible(true);
                this.setPersistenceRequired();
            }
        }

        public static AttributeSupplier.Builder createAttributes() {
            return PathfinderMob.createMobAttributes()
                    .add(Attributes.MAX_HEALTH, 20.0D)
                    .add(Attributes.MOVEMENT_SPEED, 0.25D)
                    .add(Attributes.FOLLOW_RANGE, 24.0D);
        }

        public void setStyle(Style style) {
            this.style = style;
        }

        public Style getStyle() {
            return style;
        }

        @Override
        public void tick() {
            super.tick();

            if (this.level().isClientSide) return;

            if (pauseTimer > 0) {
                pauseTimer--;
                this.getNavigation().stop();
                return;
            }

            if (moveTimer <= 0 || goalPos == null
                    || this.position().distanceTo(goalPos) < 2.0D) {

                if (ThreadLocalRandom.current().nextInt(5) == 0) {
                    pauseTimer = 15 + ThreadLocalRandom.current().nextInt(25);
                    return;
                }

                goalPos = pickNextSpot();
                moveTimer = 30 + ThreadLocalRandom.current().nextInt(40);

            } else {
                moveTimer--;
            }

            Vec3 look = this.getLookAngle().normalize();

            BlockPos ahead = BlockPos.containing(
                    this.getX() + look.x * 1.2D,
                    this.getY(),
                    this.getZ() + look.z * 1.2D
            );

            if (isUnsafe(ahead)) {
                this.getNavigation().stop();
                goalPos = pickNextSpot();
                return;
            }

            double speed = this.getAttributeValue(Attributes.MOVEMENT_SPEED)
                    * style.speedMult;

            this.getNavigation().moveTo(goalPos.x, goalPos.y, goalPos.z, speed);
            this.getLookControl().setLookAt(goalPos.x, this.getEyeY(), goalPos.z);
        }

        private Vec3 pickNextSpot() {
            LivingEntity visibleTarget = findVisibleLiving();

            if (visibleTarget != null && style == Style.AGGRESSIVE) {
                return visibleTarget.position();
            }

            for (int i = 0; i < 6; i++) {
                double ang = ThreadLocalRandom.current().nextDouble() * Math.PI * 2.0D;
                double dist = 5.0D + ThreadLocalRandom.current().nextDouble() * 10.0D;

                int x = Mth.floor(this.getX() + Math.cos(ang) * dist);
                int z = Mth.floor(this.getZ() + Math.sin(ang) * dist);

                if (!this.level().hasChunkAt(new BlockPos(x, (int) this.getY(), z))) {
                    continue;
                }

                int y = this.level().getHeight(
                        Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z
                );

                BlockPos pos = new BlockPos(x, y, z);

                if (!isUnsafe(pos)) {
                    return Vec3.atBottomCenterOf(pos);
                }
            }

            return this.position();
        }

        private LivingEntity findVisibleLiving() {
            List<LivingEntity> list = this.level().getEntitiesOfClass(
                    LivingEntity.class,
                    this.getBoundingBox().inflate(16.0D),
                    e -> e != this && e.isAlive()
                            && !(e instanceof FreeBotEntity)
                            && !(e instanceof Player)
            );

            for (LivingEntity e : list) {
                HitResult hit = this.level().clip(new ClipContext(
                        this.getEyePosition(),
                        e.getEyePosition(),
                        ClipContext.Block.COLLIDER,
                        ClipContext.Fluid.NONE,
                        this
                ));

                if (hit.getType() == HitResult.Type.MISS) {
                    return e;
                }
            }

            return null;
        }

        private boolean isUnsafe(BlockPos pos) {
            int airCount = 0;

            for (int i = 0; i <= 4; i++) {
                BlockPos p = pos.below(i);
                BlockState st = this.level().getBlockState(p);

                if (st.getFluidState().is(net.minecraft.tags.FluidTags.LAVA)) {
                    return true;
                }

                if (!st.getCollisionShape(this.level(), p).isEmpty()) {
                    return airCount > 3;
                }

                airCount++;
            }

            return true;
        }
    }

    public static class MenuActionPacket {

        private final int mode;
        private final int amount;

        public MenuActionPacket(int mode, int amount) {
            this.mode = mode;
            this.amount = amount;
        }

        public static void encode(MenuActionPacket msg, FriendlyByteBuf buf) {
            buf.writeInt(msg.mode);
            buf.writeInt(msg.amount);
        }

        public static MenuActionPacket decode(FriendlyByteBuf buf) {
            return new MenuActionPacket(buf.readInt(), buf.readInt());
        }

        public static void handle(MenuActionPacket msg, Supplier<NetworkEvent.Context> ctx) {
            ctx.get().enqueueWork(() -> {
                ServerPlayer player = ctx.get().getSender();
                if (player == null) return;

                ServerLevel level = player.serverLevel();
                AABB area = player.getBoundingBox().inflate(64.0D);

                if (msg.mode == 1) {
                    int amount = Mth.clamp(msg.amount, 1, 20);

                    for (int i = 0; i < amount; i++) {
                        FreeBotEntity bot = FREE_BOT.get().create(level);

                        if (bot != null) {
                            bot.moveTo(
                                    player.getX() + (i % 3) * 1.5D,
                                    player.getY(),
                                    player.getZ() + (i / 3) * 1.5D,
                                    0, 0
                            );
                            level.addFreshEntity(bot);
                        }
                    }

                    player.sendSystemMessage(Component.literal("Заспавнено ботів: " + amount));

                } else if (msg.mode == 2) {
                    List<FreeBotEntity> bots = level.getEntitiesOfClass(FreeBotEntity.class, area);

                    if (bots.isEmpty()) {
                        player.sendSystemMessage(Component.literal("Ботів поруч немає"));
                        return;
                    }

                    Style next = bots.get(0).getStyle().next();
                    for (FreeBotEntity b : bots) {
                        b.setStyle(next);
                    }

                    player.sendSystemMessage(Component.literal("Режим ботів поруч: " + next.title));

                } else if (msg.mode == 3) {
                    List<FreeBotEntity> bots = level.getEntitiesOfClass(FreeBotEntity.class, area);

                    for (FreeBotEntity b : bots) {
                        b.discard();
                    }

                    player.sendSystemMessage(Component.literal("Прибрано ботів поруч: " + bots.size()));
                }
            });

            ctx.get().setPacketHandled(true);
        }
    }

    // MOD bus: клавіша + рендерер
    @Mod.EventBusSubscriber(
            modid = MOD_ID,
            bus = Mod.EventBusSubscriber.Bus.MOD,
            value = Dist.CLIENT
    )
    public static class ClientEvents {

        public static final KeyMapping OPEN_MENU_KEY = new KeyMapping(
                "key.aibotsmenu.open",
                InputConstants.Type.KEYSYM,
                GLFW.GLFW_KEY_EQUAL,
                "key.categories.misc"
        );

        @SubscribeEvent
        public static void onRegisterKeys(RegisterKeyMappingsEvent event) {
            event.register(OPEN_MENU_KEY);
        }

        @SubscribeEvent
        public static void onRegisterRenderers(EntityRenderersEvent.RegisterRenderers event) {
            event.registerEntityRenderer(FREE_BOT.get(), BotRenderer::new);
        }
    }

    public static class BotRenderer
            extends HumanoidMobRenderer<FreeBotEntity, HumanoidModel<FreeBotEntity>> {

        private static final ResourceLocation TEXTURE =
                new ResourceLocation("textures/entity/player/wide/steve.png");

        public BotRenderer(EntityRendererProvider.Context ctx) {
            super(ctx, new HumanoidModel<>(ctx.bakeLayer(ModelLayers.PLAYER)), 0.5f);
        }

        @Override
        public ResourceLocation getTextureLocation(FreeBotEntity entity) {
            return TEXTURE;
        }
    }

    // FORGE bus: натискання клавіші
    @Mod.EventBusSubscriber(
            modid = MOD_ID,
            bus = Mod.EventBusSubscriber.Bus.FORGE,
            value = Dist.CLIENT
    )
    public static class ForgeClientEvents {

        @SubscribeEvent
        public static void onKeyInput(InputEvent.Key event) {
            Minecraft mc = Minecraft.getInstance();

            if (mc.player != null && mc.screen == null
                    && ClientEvents.OPEN_MENU_KEY.consumeClick()) {
                mc.setScreen(new BotMenuScreen());
            }
        }
    }

    public static class BotMenuScreen extends Screen {

        private int spawnCount = 5;

        public BotMenuScreen() {
            super(Component.literal("Меню AI-ботів"));
        }

        @Override
        protected void init() {
            int cx = this.width / 2;
            int cy = this.height / 2;

            addRenderableWidget(Button.builder(
                    Component.literal("Кількість: " + spawnCount),
                    btn -> {
                        spawnCount = (spawnCount >= 20) ? 1 : spawnCount + 4;
                        btn.setMessage(Component.literal("Кількість: " + spawnCount));
                    }
            ).bounds(cx - 100, cy - 50, 200, 20).build());

            addRenderableWidget(Button.builder(
                    Component.literal("Заспавнити ботів"),
                    btn -> {
                        CHANNEL.sendToServer(new MenuActionPacket(1, spawnCount));
                        this.onClose();
                    }
            ).bounds(cx - 100, cy - 24, 200, 20).build());

            addRenderableWidget(Button.builder(
                    Component.literal("Змінити стиль"),
                    btn -> CHANNEL.sendToServer(new MenuActionPacket(2, 0))
            ).bounds(cx - 100, cy + 2, 200, 20).build());

            addRenderableWidget(Button.builder(
                    Component.literal("Прибрати ботів поруч"),
                    btn -> {
                        CHANNEL.sendToServer(new MenuActionPacket(3, 0));
                        this.onClose();
                    }
            ).bounds(cx - 100, cy + 28, 200, 20).build());
        }

        @Override
        public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            this.renderBackground(g);
            g.drawCenteredString(this.font, this.title, this.width / 2, this.height / 2 - 75, 0xFFFFFF);
            super.render(g, mouseX, mouseY, partialTick);
        }

        @Override
        public boolean isPauseScreen() {
            return false;
        }
    }
                }
