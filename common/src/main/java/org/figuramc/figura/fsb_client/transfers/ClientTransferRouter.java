package org.figuramc.figura.fsb_client.transfers;

import org.figuramc.fsb2.api.transfer.TransferInbox;
import org.figuramc.fsb2.api.transfer.TransferOutbox;
import org.figuramc.fsb2.api.utils.Locking;
import org.jetbrains.annotations.Nullable;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.locks.ReentrantReadWriteLock;

public class ClientTransferRouter {
    private final ConcurrentMap<Integer, TransferInbox> inbound = new ConcurrentHashMap<>();
    private final ReentrantReadWriteLock inboundLock = new ReentrantReadWriteLock();
    private final ConcurrentMap<Integer, TransferOutbox> outbound = new ConcurrentHashMap<>();
    private final ReentrantReadWriteLock outboundLock = new ReentrantReadWriteLock();
    private int nextInboundID = 0;
    private int nextOutboundID = 0;

    public @Nullable TransferInbox getInbox(int id) {
        try (Locking.Resource ignored = Locking.use(inboundLock.readLock())) {
            return inbound.getOrDefault(id, null);
        }
    }

    public @Nullable TransferOutbox getOutbox(int id) {
        try (Locking.Resource ignored = Locking.use(outboundLock.readLock())) {
            return outbound.getOrDefault(id, null);
        }
    }

    public TransferOutbox newOutbox(byte[] data, int targetSizePerChunk) {
        try (Locking.Resource ignored = Locking.use(outboundLock.writeLock())) {
            TransferOutbox outbox = new TransferOutbox(nextOutboundID, data, targetSizePerChunk);
            nextOutboundID++;
            outbound.put(outbox.localID, outbox);
            return outbox;
        }
    }

    public void disposeOutbox(TransferOutbox it) {
        try (Locking.Resource ignored = Locking.use(outboundLock.writeLock())) {
            outbound.remove(it.localID);
        }
    }
}
