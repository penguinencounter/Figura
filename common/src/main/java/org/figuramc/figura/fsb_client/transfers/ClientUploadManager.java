package org.figuramc.figura.fsb_client.transfers;

import org.figuramc.figura.fsb_client.ClientSession;
import org.figuramc.figura.fsb_client.FSBClient;
import org.figuramc.figura.fsb_client.FSBClientEvents;
import org.figuramc.fsb2.api.except.FSBStateException;
import org.figuramc.fsb2.api.packets.c2s.C2SBeginUploadPacket;
import org.figuramc.fsb2.api.packets.transfer.TransferAbortPacket;
import org.figuramc.fsb2.api.packets.transfer.TransferChunkPacket;
import org.figuramc.fsb2.api.transfer.TransferOutbox;
import org.figuramc.fsb2.api.transfer.TransferOutboxCallbacks;
import org.figuramc.fsb2.api.utils.Scheduler;
import org.jetbrains.annotations.Nullable;

public class ClientUploadManager {
    public enum UploadStateMachine {
        NOT_STARTED,
        NOT_APPROVED,
        TRANSFER,
        TRANSFER_DONE,
        COMPLETE,
        REJECTED
    }

    public static class InProgressUpload {
        private final byte[] data;
        private final String slot;
        private TransferOutbox outbox = null;
        private UploadStateMachine state = UploadStateMachine.NOT_STARTED;
        private String message;

        private InProgressUpload(byte[] data, String slot) {
            this.data = data;
            this.slot = slot;
        }

        public boolean begin() {
            if (state != UploadStateMachine.NOT_STARTED) return false;
            ClientSession session = FSBClient.clientSession();
            if (session == null) return false;
            outbox = session.transfer.newOutbox(data, TransferChunkPacket.MAX_CHUNK_SIZE_C2S);
            setup(outbox, session); // bind as needed
            C2SBeginUploadPacket packet = new C2SBeginUploadPacket(
                    outbox.getNetworkedID(),
                    slot,
                    outbox.toProperties()
            );
            if (!FSBClient.networking.trySend(packet)) return false;
            state = UploadStateMachine.NOT_APPROVED;
            return true;
        }

        public boolean approve() {
            if (state != UploadStateMachine.NOT_APPROVED) return false;
            if (outbox == null) throw new IllegalStateException("wow that's not safe");
            if (!FSBClient.networking.trySend(outbox.produceHeader())) return false;
            state = UploadStateMachine.TRANSFER;
            return true;
        }

        public boolean reject(String message) {
            if (state == UploadStateMachine.COMPLETE) return false;
            if (state == UploadStateMachine.REJECTED) return false;
            outbox.reject("upload rejected: " + message);
            state = UploadStateMachine.REJECTED;
            this.message = message;
            currentUpload = null;
            return true;
        }

        public void transferDone() {
            if (state != UploadStateMachine.TRANSFER) return;
            FSBClient.FSB_LOGGER.info("upload: transfer complete");
            state = UploadStateMachine.TRANSFER_DONE;
        }

        public boolean complete(String message) {
            if (state == UploadStateMachine.REJECTED) return false;
            if (state == UploadStateMachine.COMPLETE) return false;
            FSBClient.FSB_LOGGER.info("upload: fully complete");
            state = UploadStateMachine.COMPLETE;
            this.message = message;
            currentUpload = null;
            return true;
        }

        public String getMessage() {
            return message;
        }
    }

    public static @Nullable InProgressUpload currentUpload = null;

    public static boolean startUploading(byte[] data, String slot) {
        if (currentUpload != null) return false;
        currentUpload = new InProgressUpload(data, slot);
        currentUpload.begin();
        return true;
    }

    public static void setup(TransferOutbox outbox, ClientSession session) {
        Scheduler.Watchdog watchdog = new Scheduler.Watchdog(() -> outbox.reject("timed out (client)"), 5.0);
        session.scheduler.enqueue(watchdog);
        outbox.callbacks = new UploadEventHandler(watchdog, FSBClientEvents.INSTANCE, session);
    }

    @SuppressWarnings("ClassCanBeRecord")
    private static class UploadEventHandler implements TransferOutboxCallbacks {
        private final Scheduler.Watchdog watchdog;
        private final FSBClientEvents eventBus;
        private final ClientSession session;

        private UploadEventHandler(Scheduler.Watchdog watchdog, FSBClientEvents eventBus, ClientSession session) {
            this.watchdog = watchdog;
            this.eventBus = eventBus;
            this.session = session;
        }

        @Override
        public void onAcknowledge(TransferOutbox it) {
            watchdog.kick(5.0);

            // send 40 per second
            session.scheduler.enqueue(new Scheduler.RealTimeInterval(
                    () -> {
                        if (it.getState() == TransferOutbox.State.IDLE_ACK) return true; // wait a bit
                        if (it.getState() != TransferOutbox.State.SENDING) return false; // wait a bit
                        TransferChunkPacket chunkPacket;
                        try {
                            chunkPacket = it.produceNextChunk();
                        } catch (FSBStateException e) {
                            it.reject("error! " + e);
                            FSBClient.networking.trySend(new TransferAbortPacket(it.localID));
                            return false;
                        }
                        if (chunkPacket == null) return false;
                        if (!FSBClient.networking.trySend(chunkPacket)) {
                            it.reject("disconnected");
                            return false;
                        }
                        return true;
                    }, 0.025
            ));
        }

        @Override
        public void onProgress(TransferOutbox it, int sent, int total) {
            watchdog.kick(5.0);
            eventBus.uploadProgressed.dispatch(new FSBClientEvents.UploadProgress(sent, total), session);
        }

        @Override
        public void onComplete(TransferOutbox it) {
            watchdog.cancel();
            if (currentUpload != null) currentUpload.transferDone();
        }

        @Override
        public void onReject(TransferOutbox it, String reason) {
            watchdog.cancel();
            if (currentUpload != null) {
                if (currentUpload.reject(reason))
                    eventBus.uploadFailed.dispatch(new FSBClientEvents.UploadStateChange(it.getReason()), session);
            }
        }
    }
}
