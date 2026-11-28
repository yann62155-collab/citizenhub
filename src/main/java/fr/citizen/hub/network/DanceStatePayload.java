package fr.citizen.hub.network;

import fr.citizen.hub.CitizenHub;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Serveur -> clients : tel joueur danse telle danse ("" = il s'arrête). */
public record DanceStatePayload(int entityId, String dance) implements CustomPacketPayload {
    public static final Type<DanceStatePayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(CitizenHub.MODID, "dance_state"));

    public static final StreamCodec<FriendlyByteBuf, DanceStatePayload> CODEC = StreamCodec.of(
            (buf, p) -> { buf.writeVarInt(p.entityId); buf.writeUtf(p.dance, 64); },
            buf -> new DanceStatePayload(buf.readVarInt(), buf.readUtf(64)));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
