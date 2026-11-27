package com.collab.server.integration;

import com.collab.common.dto.quiz.CreateQuestionRequest;
import com.collab.common.dto.quiz.CreateQuizRequest;
import com.collab.common.exception.CollabException;
import com.collab.common.exception.ErrorCode;
import com.collab.common.protocol.udp.RoomMulticastMapper;
import com.collab.server.model.FileTransferEntity;
import com.collab.server.model.LinkPreviewEntity;
import com.collab.server.model.MessageEntity;
import com.collab.server.model.QuizEntity;
import com.collab.server.model.QuizQuestionEntity;
import com.collab.server.model.QuizSubmissionEntity;
import com.collab.server.model.RoomEntity;
import com.collab.server.model.UserEntity;
import com.collab.server.repository.FileTransferRepository;
import com.collab.server.repository.LinkPreviewRepository;
import com.collab.server.repository.MessageRepository;
import com.collab.server.repository.QuizRepository;
import com.collab.server.repository.RoomRepository;
import com.collab.server.repository.UserRepository;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Thread-safe in-memory repositories used solely for fast loopback integration tests.
 */
final class InMemoryTestRepos {

    static final class MemUserRepo implements UserRepository {
        private final AtomicLong seq = new AtomicLong(1);
        private final Map<Long, UserEntity> byId = new ConcurrentHashMap<>();

        @Override
        public Optional<UserEntity> findByUsername(String username) {
            return byId.values().stream().filter(u -> u.username().equals(username)).findFirst();
        }

        @Override
        public Optional<UserEntity> findById(long userId) {
            return Optional.ofNullable(byId.get(userId));
        }

        @Override
        public UserEntity create(String username, String passwordHash, String displayName, String role) {
            long id = seq.getAndIncrement();
            UserEntity u = new UserEntity(id, username, passwordHash, displayName, role, Instant.now());
            byId.put(id, u);
            return u;
        }
    }

    static final class MemRoomRepo implements RoomRepository {
        private final AtomicLong seq = new AtomicLong(1);
        private final Map<Long, RoomEntity> rooms = new ConcurrentHashMap<>();
        private final Map<Long, Set<Long>> members = new ConcurrentHashMap<>();

        @Override
        public RoomEntity create(String name, String description, long createdBy) {
            long id = seq.getAndIncrement();
            RoomEntity room = new RoomEntity(id, name, description,
                    RoomMulticastMapper.multicastIpForRoom(id),
                    RoomMulticastMapper.multicastPortForRoom(id),
                    createdBy, Instant.now());
            rooms.put(id, room);
            return room;
        }

        @Override
        public Optional<RoomEntity> findById(long roomId) {
            return Optional.ofNullable(rooms.get(roomId));
        }

        @Override
        public Optional<RoomEntity> findByName(String name) {
            return rooms.values().stream().filter(r -> r.name().equals(name)).findFirst();
        }

        @Override
        public List<RoomEntity> findAll() {
            return rooms.values().stream().sorted(Comparator.comparingLong(RoomEntity::id)).toList();
        }

        @Override
        public void addMember(long roomId, long userId) {
            members.computeIfAbsent(roomId, k -> ConcurrentHashMap.newKeySet()).add(userId);
        }

        @Override
        public void removeMember(long roomId, long userId) {
            Set<Long> set = members.get(roomId);
            if (set != null) {
                set.remove(userId);
            }
        }

        @Override
        public boolean isMember(long roomId, long userId) {
            Set<Long> set = members.get(roomId);
            return set != null && set.contains(userId);
        }
    }

    static final class MemMessageRepo implements MessageRepository {
        private final AtomicLong seq = new AtomicLong(1);
        private final List<MessageEntity> messages = new ArrayList<>();
        private final UserRepository userRepo;

        MemMessageRepo(UserRepository userRepo) {
            this.userRepo = userRepo;
        }

        @Override
        public synchronized MessageEntity save(long roomId, long senderId, String messageType, String content) {
            UserEntity u = userRepo.findById(senderId).orElseThrow();
            MessageEntity m = new MessageEntity(
                    seq.getAndIncrement(), roomId, senderId, u.username(), u.displayName(),
                    messageType, content, Instant.now());
            messages.add(m);
            return m;
        }

        @Override
        public synchronized List<MessageEntity> findBefore(long roomId, Long beforeMessageId, int limit) {
            List<MessageEntity> filtered = messages.stream()
                    .filter(m -> m.roomId() == roomId)
                    .filter(m -> beforeMessageId == null || m.id() < beforeMessageId)
                    .toList();
            int start = Math.max(0, filtered.size() - limit);
            return filtered.subList(start, filtered.size());
        }

        @Override
        public synchronized boolean existsInRoom(long messageId, long roomId) {
            return messages.stream().anyMatch(m -> m.id() == messageId && m.roomId() == roomId);
        }
    }

    static final class MemLinkPreviewRepo implements LinkPreviewRepository {
        private final Map<String, LinkPreviewEntity> cache = new ConcurrentHashMap<>();

        @Override
        public Optional<LinkPreviewEntity> findFreshByUrlHash(String urlHash, Instant now) {
            LinkPreviewEntity e = cache.get(urlHash);
            return (e != null && e.expiresAt().isAfter(now)) ? Optional.of(e) : Optional.empty();
        }

        @Override
        public void upsert(LinkPreviewEntity entity) {
            cache.put(entity.urlHash(), entity);
        }
    }

    static final class MemFileTransferRepo implements FileTransferRepository {
        private final Map<String, FileTransferEntity> map = new ConcurrentHashMap<>();

        @Override
        public void create(FileTransferEntity entity) {
            map.put(entity.transferId(), entity);
        }

        @Override
        public void updateStatus(String transferId, String status, long bytesTransferred, Long receiverId) {
            map.computeIfPresent(transferId, (k, v) -> new FileTransferEntity(
                    v.transferId(), v.roomId(), v.senderId(),
                    receiverId != null ? receiverId : v.receiverId(),
                    v.fileName(), v.fileSize(), v.sha256Hash(), status, bytesTransferred, Instant.now()));
        }

        @Override
        public Optional<FileTransferEntity> findById(String transferId) {
            return Optional.ofNullable(map.get(transferId));
        }
    }

    static final class MemQuizRepo implements QuizRepository {
        private final AtomicLong quizSeq = new AtomicLong(1);
        private final AtomicLong qSeq = new AtomicLong(1);
        private final AtomicLong subSeq = new AtomicLong(1);
        private final Map<Long, QuizEntity> quizzes = new ConcurrentHashMap<>();
        private final Map<Long, List<QuizQuestionEntity>> questions = new ConcurrentHashMap<>();
        private final List<QuizSubmissionEntity> submissions = new ArrayList<>();
        private final UserRepository userRepo;

        MemQuizRepo(UserRepository userRepo) {
            this.userRepo = userRepo;
        }

        @Override
        public List<QuizEntity> listActiveQuizzes(Long roomId) {
            return quizzes.values().stream()
                    .filter(QuizEntity::active)
                    .filter(q -> roomId == null || q.roomId() == null || q.roomId().equals(roomId))
                    .toList();
        }

        @Override
        public int countQuestions(long quizId) {
            return questions.getOrDefault(quizId, List.of()).size();
        }

        @Override
        public Optional<QuizEntity> findQuizById(long quizId) {
            return Optional.ofNullable(quizzes.get(quizId));
        }

        @Override
        public List<QuizQuestionEntity> findQuestionsByQuizId(long quizId) {
            return questions.getOrDefault(quizId, List.of());
        }

        @Override
        public QuizEntity createQuiz(CreateQuizRequest request, long createdBy) {
            long id = quizSeq.getAndIncrement();
            QuizEntity entity = new QuizEntity(id, request.roomId(), request.title(),
                    request.description(), request.durationSec(), createdBy, true, Instant.now());
            quizzes.put(id, entity);
            List<QuizQuestionEntity> qs = new ArrayList<>();
            int order = 1;
            for (CreateQuestionRequest cr : request.questions()) {
                qs.add(new QuizQuestionEntity(qSeq.getAndIncrement(), id, order++, cr.prompt(),
                        cr.options(), cr.correctIndex(), cr.points()));
            }
            questions.put(id, qs);
            return entity;
        }

        @Override
        public synchronized boolean hasUserSubmitted(long quizId, long userId) {
            return submissions.stream().anyMatch(s -> s.quizId() == quizId && s.userId() == userId);
        }

        @Override
        public synchronized QuizSubmissionEntity saveSubmissionAtomic(
                long quizId, long userId, int score, int maxScore, long durationMs, List<GradedAnswer> answers) {
            if (hasUserSubmitted(quizId, userId)) {
                throw new CollabException(ErrorCode.CONFLICT, "Duplicate submission");
            }
            UserEntity user = userRepo.findById(userId)
                    .orElse(new UserEntity(userId, "user" + userId, "", "User " + userId, "MEMBER", Instant.now()));
            QuizSubmissionEntity sub = new QuizSubmissionEntity(
                    subSeq.getAndIncrement(), quizId, userId, user.username(), user.displayName(),
                    score, maxScore, durationMs, Instant.now());
            submissions.add(sub);
            return sub;
        }

        @Override
        public synchronized List<QuizSubmissionEntity> findLeaderboard(long quizId, int limit) {
            return submissions.stream()
                    .filter(s -> s.quizId() == quizId)
                    .sorted(Comparator.comparingInt(QuizSubmissionEntity::score).reversed()
                            .thenComparingLong(QuizSubmissionEntity::durationMs))
                    .limit(limit)
                    .toList();
        }
    }
}
