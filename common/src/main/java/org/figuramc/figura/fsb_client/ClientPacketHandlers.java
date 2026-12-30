package org.figuramc.figura.fsb_client;

import org.figuramc.figura.fsb_client.transfers.ClientUploadManager;
import org.figuramc.fsb2.api.except.FSBStateException;
import org.figuramc.fsb2.api.packets.s2c.S2CHelloPacket;
import org.figuramc.fsb2.api.packets.s2c.S2CReconfigurePacket;
import org.figuramc.fsb2.api.packets.s2c.S2CUploadResponsePacket;
import org.figuramc.fsb2.api.packets.transfer.TransferAckPacket;
import org.figuramc.fsb2.api.packets.transfer.TransferCompletePacket;
import org.figuramc.fsb2.api.transfer.TransferOutbox;

public final class ClientPacketHandlers {
    private final ClientSession session;

    ClientPacketHandlers(ClientSession session) {
        this.session = session;
    }

    void setup() {
        try {
            // Transfers
            session.onReceive(TransferAckPacket.REC, this::onTransferAck);
            session.onReceive(TransferCompletePacket.REC, this::onTransferComplete);
            // todo the rest of them

            // Other stuff
            session.onReceive(S2CHelloPacket.REC, this::onHello);
            session.onReceive(S2CReconfigurePacket.REC, this::onReconfigure);
            session.onReceive(S2CUploadResponsePacket.REC, this::onUploadResponse);
        } catch (FSBStateException e) {
            throw new RuntimeException(e);
        }
    }

    private void onTransferAck(TransferAckPacket packet, Object c) {
        try {
            TransferOutbox outbox = session.getOutbox(null, packet.networkedID);
            if (outbox != null) outbox.accepted();
            else throw new IllegalArgumentException(String.format("no match for transfer/ack #%d", packet.networkedID));
        } catch (FSBStateException | RuntimeException e) {
            FSBClient.FSB_LOGGER.warn("Failed to handle transfer/ack", e);
        }
    }

    private void onTransferComplete(TransferCompletePacket packet, Object c) {
        try {
            TransferOutbox outbox = session.getOutbox(null, packet.networkedID);
            if (outbox != null) {
                if (packet.isSuccess) outbox.complete(packet.reason);
                else outbox.reject(packet.reason);
            } else throw new IllegalArgumentException(String.format(
                    "no match for transfer/complete #%d",
                    packet.networkedID
            ));
        } catch (RuntimeException e) {
            FSBClient.FSB_LOGGER.warn("Failed to handle transfer/complete", e);
        }
    }

    private void onHello(S2CHelloPacket packet, Object c) {
        if (session.getState() != ClientSession.StateMachine.HANDSHAKE) return;
        session.serverData = packet.serverId;
        // TODO: Prompt user
        FSBClientEvents.INSTANCE.serverConnected.dispatch(
                        new FSBClientEvents.ServerID(
                                session.serverData,
                                session.srvIP,
                                session.srvName
                        ), session
                )
                .thenAccept(policy -> {
                    if (policy == null) {
                        session.logger.warn(
                                "SERVER_CONNECTED event dispatch resulted in no result. defaulting to ASK, but one or more of your addons is broken");
                        policy = ConnectionPolicyManager.ConnectionPolicy.ASK;
                    }
                    session.logger.info("target policy for '{}' is {}", session.srvName, policy);
                    switch (policy) {
                        case CONNECT -> session.connectAnnounce();
                        case IGNORE -> session.state = ClientSession.StateMachine.INVISIBLE;
                        case ASK -> session.state = ClientSession.StateMachine.USER_REQUIRED;
                    }
                });
    }

    private void onReconfigure(S2CReconfigurePacket packet, Object c) {
        // We accept this packet in all states in order to display up-to-date information in the UI
        session.serverData = packet.serverId;
        FSBClientEvents.INSTANCE.serverReconfigured.dispatch(
                new FSBClientEvents.ServerID(
                        session.serverData,
                        session.srvIP,
                        session.srvName
                ), session
        );
    }

    private void onUploadResponse(S2CUploadResponsePacket packet, Object c) {
        switch (packet.status) {
            case REJECT -> {
                if (ClientUploadManager.currentUpload != null) {
                    ClientUploadManager.currentUpload.reject(packet.message);
                }
            }
            case CONTINUE -> {
                if (ClientUploadManager.currentUpload != null) {
                    ClientUploadManager.currentUpload.approve();
                }
            }
            case COMPLETE -> {
                if (ClientUploadManager.currentUpload != null) {
                    ClientUploadManager.currentUpload.complete(packet.message);
                }
            }
        }
    }
}
