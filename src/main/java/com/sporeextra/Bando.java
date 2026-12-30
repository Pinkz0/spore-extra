package com.sporeextra;

import net.minecraft.ChatFormatting;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.MemoryStatus;
import net.minecraft.world.entity.animal.AbstractGolem;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.boss.wither.WitherBoss;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.monster.warden.Warden;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.*;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.List;
import java.util.UUID;

/** Cambio de bando de los mobs hostiles. */
public class Bando {
    private static final String AGRESOR = "sporeextra_agresor";
    private static final String ESPERA = "sporeextra_espera";
    private static final String HASTA = "sporeextra_hasta";
    private static final String CLIC = "sporeextra_clic";
    private static final String CLIC_T = "sporeextra_clic_t";
    private static final long DURACION_ENFADO = 600; // 30 s
    private static final TagKey<EntityType<?>> JEFES =
            TagKey.create(Registries.ENTITY_TYPE, new ResourceLocation("forge", "bosses"));

    static final ForgeConfigSpec CONFIG;
    private static final ForgeConfigSpec.IntValue META_INFECTADOS, META_EVOLUCIONADOS;
    private static final ForgeConfigSpec.ConfigValue<List<? extends String>> EVOLUCIONADOS, ARMAS;

    static {
        ForgeConfigSpec.Builder b = new ForgeConfigSpec.Builder();
        META_INFECTADOS = b.defineInRange("infectados_necesarios", 50, 1, 100000);
        META_EVOLUCIONADOS = b.defineInRange("evolucionados_necesarios", 10, 1, 100000);
        EVOLUCIONADOS = b.comment("IDs que cuentan como evolucionados").defineList("evolucionados",
                List.of("spore:knight", "spore:griefer", "spore:braiomil", "spore:leaper", "spore:slasher",
                        "spore:spitter", "spore:volatile", "spore:howler", "spore:stalker", "spore:brute",
                        "spore:bloater"), o -> o instanceof String);
        ARMAS = b.comment("IDs extra que cuentan como arma infectada")
                .defineList("armas_extra", List.of(), o -> o instanceof String);
        CONFIG = b.build();
    }

    private static volatile boolean activo;

    // ---------- Utilidades ----------

    static boolean esCambiado(Entity e) {
        if (!activo || !(e instanceof Mob) || SporeExtra.esDeSpore(e)) return false;
        if (e instanceof WitherBoss || e instanceof EnderDragon || e instanceof Warden
                || e.getType().is(JEFES)) return false;
        return e instanceof Enemy || e.getType().getCategory() == MobCategory.MONSTER;
    }

    private static boolean jugadorReal(Entity e) {
        return e instanceof Player && !(e instanceof FakePlayer);
    }

    private static LivingEntity buscarInfectado(Mob mob, double radio) {
        return mob.level().getEntitiesOfClass(LivingEntity.class, mob.getBoundingBox().inflate(radio),
                        e -> e.isAlive() && SporeExtra.esDeSpore(e)).stream()
                .min((a, b) -> Double.compare(mob.distanceToSqr(a), mob.distanceToSqr(b)))
                .orElse(null);
    }

    /** true si ya puede atacar a ese jugador. */
    private static boolean enfadado(Mob mob, Entity jugador) {
        CompoundTag t = mob.getPersistentData();
        if (mob instanceof Creeper || !t.hasUUID(AGRESOR) || !t.getUUID(AGRESOR).equals(jugador.getUUID())) {
            return false;
        }
        return !t.hasUUID(ESPERA) && mob.level().getGameTime() < t.getLong(HASTA);
    }

    private static void fijarObjetivo(Mob mob, LivingEntity objetivo) {
        mob.setTarget(objetivo);
        if (mob.getBrain().checkMemory(MemoryModuleType.ATTACK_TARGET, MemoryStatus.REGISTERED)) {
            mob.getBrain().setMemory(MemoryModuleType.ATTACK_TARGET, objetivo);
        }
    }

    private static void olvidarObjetivo(Mob mob) {
        mob.setTarget(null);
        if (mob.getBrain().checkMemory(MemoryModuleType.ATTACK_TARGET, MemoryStatus.REGISTERED)) {
            mob.getBrain().eraseMemory(MemoryModuleType.ATTACK_TARGET);
        }
    }

    // ---------- Comportamiento ----------

    @SubscribeEvent
    public void alElegirObjetivo(LivingChangeTargetEvent event) {
        LivingEntity mob = event.getEntity();
        LivingEntity nuevo = event.getNewTarget();
        if (nuevo == null) return;
        if (mob instanceof AbstractGolem && !SporeExtra.esDeSpore(mob) && esCambiado(nuevo)) {
            event.setCanceled(true);
        } else if (esCambiado(mob) && (mob instanceof Creeper
                || (!SporeExtra.esDeSpore(nuevo) && !enfadado((Mob) mob, nuevo)))) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public void alMirarEnderman(EnderManAngerEvent event) {
        if (esCambiado(event.getEntity()) && !enfadado(event.getEntity(), event.getPlayer())) {
            event.setCanceled(true);
        }
    }

    // Sin fuego amigo accidental (contacto de slimes, flechas perdidas, etc.)
    @SubscribeEvent
    public void alAtacar(LivingAttackEvent event) {
        Entity autor = event.getSource().getEntity();
        if (jugadorReal(event.getEntity()) && esCambiado(autor)
                && !enfadado((Mob) autor, event.getEntity())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void alGolpearJugador(AttackEntityEvent event) {
        CompoundTag t = event.getEntity().getPersistentData();
        t.putInt(CLIC, event.getTarget().getId());
        t.putLong(CLIC_T, event.getEntity().level().getGameTime());
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void alSerGolpeado(LivingHurtEvent event) {
        if (event.getEntity().level().isClientSide || !esCambiado(event.getEntity())) return;
        Entity autor = event.getSource().getEntity();
        if (!jugadorReal(autor)) return;
        Mob mob = (Mob) event.getEntity();
        CompoundTag j = autor.getPersistentData();
        boolean directo = event.getSource().getDirectEntity() == autor
                && j.getInt(CLIC) == mob.getId() && j.getLong(CLIC_T) == mob.level().getGameTime();

        LivingEntity infectado = mob.getTarget() != null && SporeExtra.esDeSpore(mob.getTarget())
                ? mob.getTarget() : buscarInfectado(mob, 10);
        if (!directo && infectado != null) return; // daño accidental: sigue con el infectado

        CompoundTag t = mob.getPersistentData();
        t.putUUID(AGRESOR, autor.getUUID());
        t.putLong(HASTA, mob.level().getGameTime() + DURACION_ENFADO);
        if (infectado != null) t.putUUID(ESPERA, infectado.getUUID());
        else t.remove(ESPERA);
    }

    @SubscribeEvent
    public void alActualizar(LivingEvent.LivingTickEvent event) {
        if (!(event.getEntity().level() instanceof ServerLevel nivel)
                || !esCambiado(event.getEntity())) return;
        Mob mob = (Mob) event.getEntity();
        if ((mob.tickCount + mob.getId()) % 10 != 0) return;
        CompoundTag t = mob.getPersistentData();
        long ahora = nivel.getGameTime();

        if (t.hasUUID(ESPERA)) {
            Entity esperado = nivel.getEntity(t.getUUID(ESPERA));
            if (esperado == null || !esperado.isAlive()) {
                t.remove(ESPERA);
                t.putLong(HASTA, ahora + DURACION_ENFADO);
            } else {
                fijarObjetivo(mob, (LivingEntity) esperado);
                return;
            }
        }
        if (t.hasUUID(AGRESOR)) {
            Player jugador = nivel.getPlayerByUUID(t.getUUID(AGRESOR));
            if (jugador != null && jugador.isAlive() && enfadado(mob, jugador)) {
                if (!jugador.isCreative() && !jugador.isSpectator()) fijarObjetivo(mob, jugador);
                return;
            }
            t.remove(AGRESOR);
        }

        if (mob instanceof Creeper) {
            olvidarObjetivo(mob);
            return;
        }
        LivingEntity actual = mob.getTarget();
        if (actual != null && actual.isAlive() && SporeExtra.esDeSpore(actual)) return;
        if (actual != null) olvidarObjetivo(mob);
        LivingEntity infectado = buscarInfectado(mob, 16);
        if (infectado != null && mob.hasLineOfSight(infectado)) fijarObjetivo(mob, infectado);
    }

    // ---------- Hitos ----------

    @SubscribeEvent
    public void alMorir(LivingDeathEvent event) {
        LivingEntity victima = event.getEntity();
        if (!(victima instanceof Mob) || !(victima.level() instanceof ServerLevel nivel)
                || !SporeExtra.esDeSpore(victima) || !SporeExtra.tocado(victima)) return;
        Estado e = Estado.de(nivel.getServer());
        if (e.activo) return;
        e.infectados++;
        ResourceLocation id = ForgeRegistries.ENTITY_TYPES.getKey(victima.getType());
        if (id != null && EVOLUCIONADOS.get().contains(id.toString())) e.evolucionados++;
        e.setDirty();
        if (e.infectados == META_INFECTADOS.get()) avisar(nivel.getServer(), "Hito: Cazador");
        if (e.evolucionados == META_EVOLUCIONADOS.get()) avisar(nivel.getServer(), "Hito: Veterano");
    }

    @SubscribeEvent
    public void alUsarCdu(PlayerInteractEvent.RightClickBlock event) {
        if (!(event.getEntity() instanceof ServerPlayer jugador) || !jugadorReal(jugador)) return;
        ServerLevel nivel = jugador.serverLevel();
        BlockPos pos = event.getPos();
        if (!"spore:cdu".equals(String.valueOf(ForgeRegistries.BLOCKS.getKey(nivel.getBlockState(pos).getBlock())))
                || !"spore:ice_canister".equals(String.valueOf(ForgeRegistries.ITEMS.getKey(event.getItemStack().getItem())))) return;
        Estado e = Estado.de(nivel.getServer());
        if (e.cdu || e.activo || !hayInfeccion(nivel, pos)) return;
        e.cdu = true;
        e.setDirty();
        avisar(nivel.getServer(), "Hito: Zona fría");
    }

    private static boolean hayInfeccion(ServerLevel nivel, BlockPos centro) {
        if (!nivel.getEntitiesOfClass(Mob.class, new net.minecraft.world.phys.AABB(centro).inflate(32),
                SporeExtra::esDeSpore).isEmpty()) return true;
        for (BlockPos p : BlockPos.betweenClosed(centro.offset(-32, -8, -32), centro.offset(32, 8, 32))) {
            if (!nivel.hasChunkAt(p)) continue;
            ResourceLocation id = ForgeRegistries.BLOCKS.getKey(nivel.getBlockState(p).getBlock());
            if (id != null && id.getNamespace().equals("spore")) {
                String n = id.getPath();
                if (n.contains("infested") || n.contains("biomass") || n.contains("mycelium")
                        || n.contains("growth")) return true;
            }
        }
        return false;
    }

    private static boolean armadura(Player p) {
        for (ItemStack s : p.getInventory().armor) {
            if (!(s.getItem() instanceof ArmorItem a)
                    || (a.getMaterial() != ArmorMaterials.DIAMOND && a.getMaterial() != ArmorMaterials.NETHERITE)) {
                return false;
            }
        }
        return true;
    }

    private static boolean armaInfectada(ItemStack s) {
        ResourceLocation id = ForgeRegistries.ITEMS.getKey(s.getItem());
        if (s.isEmpty() || id == null) return false;
        if (ARMAS.get().contains(id.toString())) return true;
        return id.getNamespace().equals("spore") && id.getPath().contains("infected")
                && s.getMaxStackSize() == 1 && !(s.getItem() instanceof ArmorItem);
    }

    @SubscribeEvent
    public void alServidor(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || event.getServer().getTickCount() % 40 != 0) {
            if (event.getServer().getTickCount() <= 1) activo = Estado.de(event.getServer()).activo;
            return;
        }
        MinecraftServer servidor = event.getServer();
        Estado e = Estado.de(servidor);
        activo = e.activo;
        if (e.activo) return;
        if (!e.equipado) {
            for (ServerPlayer p : servidor.getPlayerList().getPlayers()) {
                if (armadura(p) && p.getInventory().items.stream().anyMatch(Bando::armaInfectada)
                        || armadura(p) && armaInfectada(p.getOffhandItem())) {
                    e.equipado = true;
                    e.setDirty();
                    avisar(servidor, "Hito: Equipado");
                    break;
                }
            }
        }
        if (e.cdu && e.equipado && e.infectados >= META_INFECTADOS.get()
                && e.evolucionados >= META_EVOLUCIONADOS.get()) {
            e.activo = activo = true;
            e.setDirty();
            avisar(servidor, "¡Los monstruos ahora luchan contra la infección!");
        }
    }

    private static void avisar(MinecraftServer servidor, String texto) {
        servidor.getPlayerList().broadcastSystemMessage(
                Component.literal(texto).withStyle(ChatFormatting.AQUA), false);
    }

    @SubscribeEvent
    public void comandos(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("sporeextra")
                .then(Commands.literal("estado").executes(c -> {
                    Estado e = Estado.de(c.getSource().getServer());
                    String texto = "Infectados " + e.infectados + "/" + META_INFECTADOS.get()
                            + " | Evolucionados " + e.evolucionados + "/" + META_EVOLUCIONADOS.get()
                            + " | CDU " + (e.cdu ? "sí" : "no") + " | Equipado " + (e.equipado ? "sí" : "no")
                            + " | Bando " + (e.activo ? "cambiado" : "sin cambiar");
                    c.getSource().sendSuccess(() -> Component.literal(texto), false);
                    return 1;
                }))
                .then(Commands.literal("activar").requires(s -> s.hasPermission(2)).executes(c -> {
                    Estado e = Estado.de(c.getSource().getServer());
                    e.activo = activo = true;
                    e.setDirty();
                    return 1;
                })));
    }
}
