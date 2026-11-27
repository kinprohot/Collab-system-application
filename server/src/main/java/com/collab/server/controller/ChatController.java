package com.collab.server.controller;

import com.collab.common.dto.chat.ChatHistoryRequest;
import com.collab.common.dto.chat.ChatHistoryResponse;
import com.collab.common.dto.chat.ChatMessageDto;
import com.collab.common.dto.chat.LinkPreviewDto;
import com.collab.common.dto.chat.LinkPreviewRequest;
import com.collab.common.dto.chat.SendChatRequest;
import com.collab.common.exception.CollabException;
import com.collab.common.exception.ErrorCode;
import com.collab.common.protocol.tcp.MessageType;
import com.collab.common.protocol.tcp.PacketEnvelope;
import com.collab.common.validation.InputValidator;
import com.collab.server.net.ClientSession;
import com.collab.server.net.SessionRegistry;
import com.collab.server.service.ChatService;
import com.collab.server.service.LinkPreviewService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Objects;
import java.util.concurrent.ExecutorService;

public final class ChatController {

    private static final Logger log = LoggerFactory.getLogger(ChatController.class);

    private final ChatService chatService;
    private final LinkPreviewService linkPreviewService;
    private final SessionRegistry sessionRegistry;
    private final ExecutorService linkPreviewExecutor;

    public ChatController(
            ChatService chatService,
            LinkPreviewService linkPreviewService,
            SessionRegistry sessionRegistry,
            ExecutorService linkPreviewExecutor
    ) {
        this.chatService = Objects.requireNonNull(chatService, "chatService");
        this.linkPreviewService = Objects.requireNonNull(linkPreviewService, "linkPreviewService");
        this.sessionRegistry = Objects.requireNonNull(sessionRegistry, "sessionRegistry");
        this.linkPreviewExecutor = Objects.requireNonNull(linkPreviewExecutor, "linkPreviewExecutor");
    }

    public void handleSendChat(ClientSession session, PacketEnvelope req) {
        SendChatRequest body = req.payloadAs(SendChatRequest.class);
        long senderId = session.getUser().userId();
        ChatMessageDto saved = chatService.sendMessage(body.roomId(), senderId, body.content());

        sessionRegistry.broadcastToRoom(body.roomId(),
                PacketEnvelope.of(MessageType.CHAT_MESSAGE_EVENT, "", saved));

        InputValidator.extractFirstHttpUrl(saved.content()).ifPresent(url ->
                submitPreviewAsync(body.roomId(), saved.id(), senderId, url));
    }

    public void handleHistory(ClientSession session, PacketEnvelope req) {
        ChatHistoryRequest body = req.payloadAs(ChatHistoryRequest.class);
        ChatHistoryResponse res = chatService.getHistory(
                body.roomId(), session.getUser().userId(), body.beforeMessageId(), body.limit());
        session.send(PacketEnvelope.replyTo(req.requestId(), MessageType.CHAT_HISTORY_RES, res));
    }

    public void handleLinkPreviewRequest(ClientSession session, PacketEnvelope req) {
        LinkPreviewRequest body = req.payloadAs(LinkPreviewRequest.class);
        long userId = session.getUser().userId();
        chatService.ensureRoomMember(body.roomId(), userId);
        if (body.messageId() > 0 && !chatService.messageBelongsToRoom(body.messageId(), body.roomId())) {
            throw new CollabException(ErrorCode.FORBIDDEN, "Message does not belong to target room");
        }
        submitPreviewAsync(body.roomId(), body.messageId(), userId, body.url());
    }

    private void submitPreviewAsync(long roomId, long messageId, long requesterId, String url) {
        linkPreviewExecutor.submit(() -> {
            try {
                LinkPreviewDto preview = linkPreviewService.fetchOrGetCached(roomId, messageId, requesterId, url);
                sessionRegistry.broadcastToRoom(roomId,
                        PacketEnvelope.of(MessageType.LINK_PREVIEW_EVENT, "", preview));
            } catch (Exception ex) {
                log.debug("Link preview skipped for url={}: {}", url, ex.getMessage());
            }
        });
    }
}
