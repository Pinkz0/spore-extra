package com.sporeextra;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.event.entity.living.LivingDropsEvent;
import net.minecraftforge.event.entity.living.LivingExperienceDropEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

@Mod("sporeextra")
public class SporeExtra {
    private static final String SPORE = "spore";
    private static final String TOCADO = "sporeextra_danado_por_jugador";
    private static final String TORRETA = "sporeextra_danado_cerca";
    private static final String HERIDO_POR_SPORE = "sporeextra_herido_por_spore";
    private static final double RADIO = 32.0; // 2 chunks, en horizontal
    private static final double MAX_ABAJO = 10.0;
    private static final double SE_CONSERVA = 0.4; // reducción del 60%

    public SporeExtra() {
        MinecraftForge.EVENT_BUS.register(this);
        MinecraftForge.EVENT_BUS.register(new Bando());
        ModLoadingContext.get().registerConfig(ModConfig.Type.COMMON, Bando.CONFIG);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void alRecibirDano(LivingHurtEvent event) {
        LivingEntity victima = event.getEntity();
        if (victima.level().isClientSide || victima instanceof Player) return;
        DamageSource fuente = event.getSource();
        Entity autor = fuente.getEntity() != null ? fuente.getEntity() : fuente.getDirectEntity();

        if (esDeSpore(victima)) {
            if (esJugadorReal(autor)) {
                victima.getPersistentData().putBoolean(TOCADO, true);
            } else if (autor != null && !esDeSpore(autor) && !Bando.esCambiado(autor) && cercaDeJugador(victima)) {
                victima.getPersistentData().putBoolean(TORRETA, true);
            }
        } else if (muertoPorSpore(victima, fuente)) {
            victima.getPersistentData().putBoolean(HERIDO_POR_SPORE, true);
        } else if (victima.getHealth() >= victima.getMaxHealth()) {
            // Ya se había curado del todo: se olvida el daño antiguo
            victima.getPersistentData().remove(HERIDO_POR_SPORE);
        }
    }

    private static boolean esJugadorReal(Entity e) {
        return e instanceof Player && !(e instanceof FakePlayer);
    }

    private static boolean cercaDeJugador(LivingEntity victima) {
        for (Player jugador : victima.level().players()) {
            if (!esJugadorReal(jugador) || jugador.isSpectator()) continue;
            double dx = victima.getX() - jugador.getX();
            double dz = victima.getZ() - jugador.getZ();
            if (dx * dx + dz * dz <= RADIO * RADIO
                    && jugador.getY() - victima.getY() < MAX_ABAJO) return true;
        }
        return false;
    }

    // Reducciones: se aplican al final, sobre los drops ya calculados
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void reducirBotin(LivingDropsEvent event) {
        LivingEntity victima = event.getEntity();
        if (victima instanceof Player) return;
        List<ItemEntity> drops = new ArrayList<>(event.getDrops());

        if (esDeSpore(victima)) {
            if (tocado(victima)) return;
            int total = drops.stream().mapToInt(d -> d.getItem().getCount()).sum();
            double exacto = total * SE_CONSERVA;
            int quedan = (int) exacto;
            if (victima.getRandom().nextDouble() < exacto - quedan) quedan++;
            for (int sobran = total - quedan; sobran > 0; sobran--) {
                int n = victima.getRandom().nextInt(total);
                for (ItemEntity drop : drops) {
                    n -= drop.getItem().getCount();
                    if (n < 0) {
                        quitarUno(drop);
                        break;
                    }
                }
                total--;
            }
        } else if (golpeFinalTrasSpore(victima, event.getSource())) {
            drops.stream()
                    .max(Comparator.comparingInt((ItemEntity d) -> d.getItem().getCount()))
                    .ifPresent(SporeExtra::quitarUno);
        }
        event.getDrops().removeIf(d -> d.getItem().isEmpty());
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void reducirExperiencia(LivingExperienceDropEvent event) {
        LivingEntity victima = event.getEntity();
        if (!esDeSpore(victima) && golpeFinalTrasSpore(victima, victima.getLastDamageSource())) {
            event.setDroppedExperience(Math.max(0, event.getDroppedExperience() - 1));
        }
    }

    private static boolean golpeFinalTrasSpore(LivingEntity victima, DamageSource fuente) {
        return fuente != null && esJugadorReal(fuente.getEntity())
                && victima.getPersistentData().getBoolean(HERIDO_POR_SPORE);
    }

    private static void quitarUno(ItemEntity drop) {
        ItemStack pila = drop.getItem().copy();
        pila.shrink(1);
        drop.setItem(pila);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void alSoltarBotin(LivingDropsEvent event) {
        if (sinRecompensa(event.getEntity(), event.getSource())) event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void alSoltarExperiencia(LivingExperienceDropEvent event) {
        LivingEntity victima = event.getEntity();
        if (sinRecompensa(victima, victima.getLastDamageSource())
                || (esDeSpore(victima) && !tocado(victima))) {
            event.setCanceled(true);
        }
    }

    private static boolean sinRecompensa(LivingEntity victima, DamageSource fuente) {
        if (victima instanceof Player) return false; // nunca tocar tu inventario
        // Infectados: solo depende de si el jugador los dañó
        if (esDeSpore(victima)) {
            return !tocado(victima) && !victima.getPersistentData().getBoolean(TORRETA);
        }
        // Los demás: sin botín si los mató Spore
        return muertoPorSpore(victima, fuente);
    }

    private static boolean muertoPorSpore(LivingEntity victima, DamageSource fuente) {
        if (fuente == null) return false;
        if (esDeSpore(fuente.getEntity()) || esDeSpore(fuente.getDirectEntity())) return true;
        if (fuente.typeHolder().unwrapKey()
                .map(k -> k.location().getNamespace().equals(SPORE)).orElse(false)) return true;
        // Daño sin atacante causado mientras tiene un efecto dañino de Spore
        if (fuente.getEntity() != null) return false;
        if (!(fuente.is(DamageTypes.MAGIC) || fuente.is(DamageTypes.INDIRECT_MAGIC)
                || fuente.is(DamageTypes.GENERIC) || fuente.is(DamageTypes.WITHER))) return false;
        for (MobEffectInstance efecto : victima.getActiveEffects()) {
            ResourceLocation id = ForgeRegistries.MOB_EFFECTS.getKey(efecto.getEffect());
            if (id != null && id.getNamespace().equals(SPORE)
                    && efecto.getEffect().getCategory() == MobEffectCategory.HARMFUL) return true;
        }
        return false;
    }

    static boolean tocado(LivingEntity e) {
        return e.getPersistentData().getBoolean(TOCADO);
    }

    static boolean esDeSpore(Entity e) {
        if (e == null) return false;
        ResourceLocation id = ForgeRegistries.ENTITY_TYPES.getKey(e.getType());
        return id != null && id.getNamespace().equals(SPORE);
    }
}
