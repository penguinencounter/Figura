package org.figuramc.figura.commands;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.nbt.NbtIo;
import net.minecraft.network.chat.Component;
import org.figuramc.figura.FiguraMod;
import org.figuramc.figura.avatar.Avatar;
import org.figuramc.figura.avatar.AvatarManager;
import org.figuramc.figura.avatar.local.LocalAvatarLoader;
import org.figuramc.figura.fsb_client.ClientSession;
import org.figuramc.figura.fsb_client.FSBClient;
import org.figuramc.figura.fsb_client.transfers.ClientUploadManager;
import org.figuramc.figura.utils.FiguraClientCommandSource;

import java.io.ByteArrayOutputStream;

public class FSBUploadCommand {
    public static LiteralArgumentBuilder<FiguraClientCommandSource> getCommand() {
        LiteralArgumentBuilder<FiguraClientCommandSource> leaf = LiteralArgumentBuilder.literal("fsb_upload");
        leaf.executes(FSBUploadCommand::doIt);
        return leaf;
    }

    private static int doIt(CommandContext<FiguraClientCommandSource> ctx) {
        try {
            Avatar avatar = AvatarManager.getAvatarForPlayer(FiguraMod.getLocalPlayerUUID());
            if (avatar == null) {
                ctx.getSource().figura$sendError(Component.literal("you don't have an avatar"));
                return 0;
            }
            if (FSBClient.clientSession() == null || !FSBClient.clientSession().isConnected()) {
                ctx.getSource().figura$sendError(Component.literal("no FSB, dummy"));
                return 0;
            }
            LocalAvatarLoader.loadAvatar(null, null);
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            NbtIo.writeCompressed(avatar.nbt, baos);
            ClientUploadManager.startUploading(baos.toByteArray(), "avatar");
            baos.close();
            return 1;
        } catch (Exception e) {
            ctx.getSource().figura$sendError(Component.literal("oops: " + e.getClass()
                    .getSimpleName() + ": " + e.getMessage()));
            FiguraMod.LOGGER.error("oops", e);
            return 0;
        }
    }
}
