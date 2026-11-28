package fr.citizen.hub.network;

import fr.citizen.hub.CitizenHub;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Client -> serveur : le joueur a avancé (ou bougé), il arrête de danser. */
public record StopDancePayload() implements CustomPacketPayload {
    public static final StopDancePayload INSTANCE = new StopDancePayload();
    public static final Type<StopDancePayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(CitizenHub.MODID, "stop_dance"));
    public static final StreamCodec<FriendlyByteBuf, StopDancePayload> CODEC = StreamCodec.unit(INSTANCE);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
