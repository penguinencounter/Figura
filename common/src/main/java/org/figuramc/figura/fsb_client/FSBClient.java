package org.figuramc.figura.fsb_client;

import io.netty.buffer.Unpooled;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.game.ServerboundCustomPayloadPacket;
import net.minecraft.resources.ResourceLocation;
import org.figuramc.fsb2.api.FSBConstants;
import org.figuramc.fsb2.api.PlayerSession;
import org.figuramc.fsb2.api.ProtocolSession;
import org.figuramc.fsb2.api.except.FSBArgumentException;
import org.figuramc.fsb2.api.except.FSBStateException;
import org.figuramc.fsb2.api.packets.Packet;
import org.figuramc.fsb2.api.utils.FSBLogger;
import org.figuramc.fsb2.api.utils.LoggingProxy;
import org.figuramc.fsb2.server.versioned.ServerPacketImpl;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import static org.figuramc.figura.fsb_client.FSBClientEvents.enqueueAndWait;
import static org.figuramc.figura.fsb_client.FSBClientEvents.onMainThread;

public class FSBClient {
    public static final ResourceLocation PACKET_ID = new ResourceLocation(
            FSBConstants.MOD_NAMESPACE,
            FSBConstants.FSB_PACKET_PATH
    );
    public static final NetworkingInterface networking = new NetworkingInterfaceImpl();
    private static final Logger LOG_BACKEND = LoggerFactory.getLogger(FSBClient.class);
    public static final FSBLogger FSB_LOGGER = new LoggingProxy(LOG_BACKEND);
    /**
     * FSB session information.
     */
    private static @Nullable ClientSession clientSession = null;

    public static synchronized void init() {
        // Handlers
        FSBClientEvents.INSTANCE.serverConnected.register(onMainThread(FSBClient::handleInitialConnection), 0);
        FSBClientEvents.INSTANCE.serverReconfigured.register(onMainThread(FSBClient::handleReconfigure), 0);
    }

    public static synchronized void newSession(ClientPacketListener relation) {
        if (clientSession != null) terminateSession(relation);
        FSB_LOGGER.info("Created new client FSB session @ {}", relation);
        ClientSession clientSession = new ClientSession(FSB_LOGGER, relation);
        try {
            clientSession.relate(relation, PlayerSession.SERVER);
        } catch (FSBArgumentException e) {
            throw new RuntimeException(e);
        }
        FSBClient.clientSession = clientSession;
    }

    public static synchronized void terminateSession(ClientPacketListener relation) {
        if (clientSession == null) return;
        FSB_LOGGER.info("Terminated client FSB session @ {}", relation);
        clientSession.unrelate(relation);
        clientSession = null;
    }

    public static synchronized @Nullable ClientSession clientSession() {
        return clientSession;
    }

    public static ConnectionPolicyManager.ConnectionPolicy handleInitialConnection(
            FSBClientEvents.ServerID event,
            ClientSession ignoredContext,
            ConnectionPolicyManager.ConnectionPolicy previousValue
    ) {
        if (previousValue == null)
            return ConnectionPolicyManager.get().query(event.ip);
        return previousValue;
    }

    public static void handleReconfigure(FSBClientEvents.ServerID event, ClientSession context) {
        FSB_LOGGER.info("New configuration for '{}': {}", event.displayName, event.ident);
    }

    public static void tick() {
        if (clientSession != null) clientSession.scheduler.tick();
    }

    public sealed interface NetworkingInterface {
        /**
         * Format & send a {@code packet} through the {@code connection}.
         */
        void sendTo(ClientPacketListener connection, Packet<?> packet);

        /**
         * Format & send a {@code packet} to the currently connected server.
         *
         * @throws FSBStateException when not connected to anything
         */
        void send(Packet<?> packet) throws FSBStateException;

        /**
         * Format & send a {@code packet} to the currently connected server.
         */
        boolean trySend(Packet<?> packet);
    }

    private static final class NetworkingInterfaceImpl implements NetworkingInterface {
        @Override
        public void sendTo(ClientPacketListener connection, Packet<?> packet) {
            ServerPacketImpl.Buf bufW = new ServerPacketImpl.Buf(new FriendlyByteBuf(Unpooled.buffer()));
            bufW.writeByteArray(packet.identify().netID);
            packet.write(bufW);
            connection.send(new ServerboundCustomPayloadPacket(PACKET_ID, bufW.actual()));
        }

        @Override
        public void send(Packet<?> packet) throws FSBStateException {
            if (!trySend(packet)) throw new FSBStateException("Not connected to anything for sending that packet");
        }

        @Override
        public boolean trySend(Packet<?> packet) {
            Minecraft instance = Minecraft.getInstance();
            ClientPacketListener connection = instance.getConnection();
            if (connection == null) return false;
            sendTo(connection, packet);
            return true;
        }
    }

}
