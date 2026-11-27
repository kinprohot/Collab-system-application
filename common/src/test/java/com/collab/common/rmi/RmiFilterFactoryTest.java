package com.collab.common.rmi;

import com.collab.common.dto.quiz.LeaderboardEntryDto;
import com.collab.common.dto.quiz.QuestionDto;
import com.collab.common.dto.quiz.QuizAnswerDto;
import com.collab.common.dto.quiz.QuizDetailDto;
import com.collab.common.dto.quiz.QuizResultDto;
import com.collab.common.dto.quiz.QuizSubmissionDto;
import com.collab.common.dto.quiz.QuizSummaryDto;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InvalidClassException;
import java.io.ObjectInputFilter;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.Serializable;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.rmi.RemoteException;
import java.util.HashMap;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RmiFilterFactoryTest {

    @Test
    void filter_allowsQuizDtosAndRejectsArbitraryClasses() throws Exception {
        ObjectInputFilter filter = RmiFilterFactory.createStrictQuizFilter();

        QuizSubmissionDto validSub = new QuizSubmissionDto(1L, 12000L, List.of(new QuizAnswerDto(10L, 2)));
        assertThat(roundTrip(validSub, filter)).isEqualTo(validSub);

        QuizDetailDto detail = new QuizDetailDto(
                new QuizSummaryDto(1L, 2L, "Net", "Desc", 300, 1),
                List.of(new QuestionDto(10L, 1, "Q1?", List.of("A", "B"), 10))
        );
        assertThat(roundTrip(detail, filter)).isEqualTo(detail);

        QuizResultDto result = new QuizResultDto(1L, 99L, 10, 10, 1, 1, 5000L);
        assertThat(roundTrip(result, filter)).isEqualTo(result);

        LeaderboardEntryDto lb = new LeaderboardEntryDto(1, 3L, "alice", "Alice", 10, 10, 5000L, 1700000L);
        assertThat(roundTrip(lb, filter)).isEqualTo(lb);
        List<QuizSummaryDto> streamList = List.of(new QuizSummaryDto(1L, 2L, "Net", "Desc", 300, 1)).stream().toList();
        assertThat(roundTrip(streamList, filter)).isEqualTo(streamList);

        // Arbitrary HashMap gadget / unapproved JDK class must be rejected
        HashMap<String, String> unapproved = new HashMap<>();
        unapproved.put("k", "v");
        byte[] blockedBytes = serialize(unapproved);
        try (ObjectInputStream ois = new ObjectInputStream(new ByteArrayInputStream(blockedBytes))) {
            ois.setObjectInputFilter(filter);
            assertThatThrownBy(ois::readObject).isInstanceOf(InvalidClassException.class);
        }

        // Valid RemoteException must pass; arbitrary non-QuizRemoteService dynamic proxy must be rejected
        RemoteException remoteEx = new RemoteException("AUTH_FAILED: invalid");
        assertThat(roundTrip(remoteEx, filter)).isInstanceOf(RemoteException.class);

        InvocationHandler serialHandler = (Serializable & InvocationHandler) (p, m, a) -> null;
        Object rogueProxy = Proxy.newProxyInstance(
                RmiFilterFactoryTest.class.getClassLoader(),
                new Class<?>[]{List.class},
                serialHandler);
        byte[] rogueBytes = serialize(rogueProxy);
        try (ObjectInputStream ois = new ObjectInputStream(new ByteArrayInputStream(rogueBytes))) {
            ois.setObjectInputFilter(filter);
            assertThatThrownBy(ois::readObject).isInstanceOf(InvalidClassException.class);
        }
    }

    private static Object roundTrip(Object obj, ObjectInputFilter filter) throws Exception {
        byte[] bytes = serialize(obj);
        try (ObjectInputStream ois = new ObjectInputStream(new ByteArrayInputStream(bytes))) {
            ois.setObjectInputFilter(filter);
            return ois.readObject();
        }
    }

    private static byte[] serialize(Object obj) throws Exception {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (ObjectOutputStream oos = new ObjectOutputStream(baos)) {
            oos.writeObject(obj);
        }
        return baos.toByteArray();
    }
}
