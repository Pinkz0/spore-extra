package com.sporeextra;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

/** Progreso de los hitos, guardado con el mundo. */
public class Estado extends SavedData {
    int infectados, evolucionados;
    boolean cdu, equipado, activo;

    static Estado de(MinecraftServer servidor) {
        return servidor.overworld().getDataStorage()
                .computeIfAbsent(Estado::cargar, Estado::new, "sporeextra_estado");
    }

    private static Estado cargar(CompoundTag t) {
        Estado e = new Estado();
        e.infectados = t.getInt("infectados");
        e.evolucionados = t.getInt("evolucionados");
        e.cdu = t.getBoolean("cdu");
        e.equipado = t.getBoolean("equipado");
        e.activo = t.getBoolean("activo");
        return e;
    }

    @Override
    public CompoundTag save(CompoundTag t) {
        t.putInt("infectados", infectados);
        t.putInt("evolucionados", evolucionados);
        t.putBoolean("cdu", cdu);
        t.putBoolean("equipado", equipado);
        t.putBoolean("activo", activo);
        return t;
    }
}
