package com.gleam.app.scheduler;

import com.gleam.app.entity.Member;
import com.gleam.app.entity.PointHistory;
import com.gleam.app.entity.ScheduledPointGrant;
import com.gleam.app.repository.MemberRepository;
import com.gleam.app.repository.PointHistoryRepository;
import com.gleam.app.repository.ScheduledPointGrantRepository;
import com.gleam.app.service.MemberService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PointSchedulerTest {

    @Mock ScheduledPointGrantRepository grantRepository;
    @Mock PointHistoryRepository pointHistoryRepository;
    @Mock MemberRepository memberRepository;
    @Mock MemberService memberService;

    @InjectMocks PointScheduler pointScheduler;

    @Test
    @DisplayName("実行確定できた付与だけ残高に加算し GRANT を記録する")
    void grantsWhenClaimed() {
        Member member = Member.builder().id(1L).points(100).build();
        ScheduledPointGrant grant = grant(10L, member, 300);
        when(grantRepository.findPendingGrants(any())).thenReturn(List.of(grant));
        when(grantRepository.markExecutedIfPending(eq(10L), any())).thenReturn(1);
        when(memberRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(member));

        pointScheduler.executeScheduledGrants();

        assertThat(member.getPoints()).isEqualTo(400);
        ArgumentCaptor<PointHistory> captor = ArgumentCaptor.forClass(PointHistory.class);
        verify(pointHistoryRepository).save(captor.capture());
        assertThat(captor.getValue().getTransactionType()).isEqualTo(PointHistory.TransactionType.GRANT);
        assertThat(captor.getValue().getRelatedGrant()).isSameAs(grant);
    }

    @Test
    @DisplayName("決済取り消しが先にキャンセルしていた（更新 0 件）付与は加算しない")
    void skipsWhenCanceledConcurrently() {
        Member member = Member.builder().id(1L).points(100).build();
        ScheduledPointGrant grant = grant(10L, member, 300);
        when(grantRepository.findPendingGrants(any())).thenReturn(List.of(grant));
        when(grantRepository.markExecutedIfPending(eq(10L), any())).thenReturn(0);

        pointScheduler.executeScheduledGrants();

        assertThat(member.getPoints()).isEqualTo(100);
        verify(memberRepository, never()).findByIdForUpdate(anyLong());
        verifyNoInteractions(pointHistoryRepository);
    }

    private static ScheduledPointGrant grant(Long id, Member member, int amount) {
        return ScheduledPointGrant.builder()
            .id(id)
            .member(member)
            .amount(amount)
            .grantReason(ScheduledPointGrant.GrantReason.PURCHASE)
            .scheduledAt(OffsetDateTime.now().minusHours(1))
            .build();
    }
}
