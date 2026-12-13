package com.gleam.app.service;

import com.gleam.app.entity.Member;
import com.gleam.app.entity.PointHistory;
import com.gleam.app.entity.Purchase;
import com.gleam.app.entity.ScheduledPointGrant;
import com.gleam.app.repository.*;
import org.junit.jupiter.api.BeforeEach;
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
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;

/**
 * 決済取り消し時の付与ポイント取り消しの単体テスト。
 * DB を使わず、条件付き更新（cancelIfPending / markRevokedIfExecuted）の更新件数で競合状態を再現する。
 */
@ExtendWith(MockitoExtension.class)
class PaymentServiceTest {

    @Mock MemberRepository memberRepository;
    @Mock StoreRepository storeRepository;
    @Mock CouponRepository couponRepository;
    @Mock PurchaseRepository purchaseRepository;
    @Mock ScheduledPointGrantRepository grantRepository;
    @Mock PointHistoryRepository pointHistoryRepository;
    @Mock FriendInvitationRepository friendInvitationRepository;

    @InjectMocks PaymentService paymentService;

    private static final long PURCHASE_ID = 100L;

    private Member buyer;
    private Purchase purchase;

    @BeforeEach
    void setUp() {
        buyer = member(1L, 0);
        purchase = Purchase.builder()
            .id(PURCHASE_ID)
            .member(buyer)
            .amount(11000)
            .pointsUsed(0)
            .pointsToGrant(300)
            .purchasedAt(OffsetDateTime.now().minusDays(10))
            .status(Purchase.Status.COMPLETED)
            .build();
    }

    // ------------------------------------------------------------------

    @Test
    @DisplayName("付与前キャンセル：未実行の付与はキャンセルされ、残高は変わらず REVOKE も残らない")
    void cancelBeforeGrant() {
        buyer.setPoints(500);
        ScheduledPointGrant grant = grant(10L, buyer, 300, ScheduledPointGrant.GrantReason.PURCHASE, null);
        stubCancelable(List.of(grant));
        when(grantRepository.cancelIfPending(10L)).thenReturn(1);

        paymentService.cancelPayment(PURCHASE_ID);

        assertThat(purchase.getStatus()).isEqualTo(Purchase.Status.CANCELED);
        assertThat(buyer.getPoints()).isEqualTo(500);
        verify(grantRepository, never()).markRevokedIfExecuted(anyLong());
        verify(pointHistoryRepository, never()).save(any());
    }

    @Test
    @DisplayName("付与後キャンセル：付与済みポイントを購入者の残高から差し引き、REVOKE を記録する")
    void cancelAfterGrant() {
        buyer.setPoints(1000);
        ScheduledPointGrant grant = grant(10L, buyer, 300, ScheduledPointGrant.GrantReason.PURCHASE,
            OffsetDateTime.now().minusDays(1));
        stubCancelable(List.of(grant));
        when(grantRepository.cancelIfPending(10L)).thenReturn(0);
        when(grantRepository.markRevokedIfExecuted(10L)).thenReturn(1);

        paymentService.cancelPayment(PURCHASE_ID);

        assertThat(buyer.getPoints()).isEqualTo(700);
        PointHistory revoke = singleSavedHistory();
        assertThat(revoke.getTransactionType()).isEqualTo(PointHistory.TransactionType.REVOKE);
        assertThat(revoke.getAmount()).isEqualTo(300);
        assertThat(revoke.getMember()).isSameAs(buyer);
        assertThat(revoke.getRelatedPurchase()).isSameAs(purchase);
        assertThat(revoke.getRelatedGrant()).isSameAs(grant);
    }

    @Test
    @DisplayName("紹介ポイント付与後キャンセル：紹介ポイントは招待者の残高から差し引く")
    void cancelAfterReferralGrant() {
        Member inviter = member(2L, 1500);
        buyer.setPoints(200);
        ScheduledPointGrant purchaseGrant = grant(10L, buyer, 300, ScheduledPointGrant.GrantReason.PURCHASE, null);
        ScheduledPointGrant referralGrant = grant(11L, inviter, 1000, ScheduledPointGrant.GrantReason.FRIEND_REFERRAL,
            OffsetDateTime.now().minusDays(1));
        stubCancelable(List.of(referralGrant, purchaseGrant));
        when(memberRepository.findByIdForUpdate(2L)).thenReturn(Optional.of(inviter));
        when(grantRepository.cancelIfPending(10L)).thenReturn(1);
        when(grantRepository.cancelIfPending(11L)).thenReturn(0);
        when(grantRepository.markRevokedIfExecuted(11L)).thenReturn(1);

        paymentService.cancelPayment(PURCHASE_ID);

        assertThat(inviter.getPoints()).isEqualTo(500);
        assertThat(buyer.getPoints()).isEqualTo(200);
        PointHistory revoke = singleSavedHistory();
        assertThat(revoke.getTransactionType()).isEqualTo(PointHistory.TransactionType.REVOKE);
        assertThat(revoke.getMember()).isSameAs(inviter);
        assertThat(revoke.getAmount()).isEqualTo(1000);
        assertThat(revoke.getRelatedGrant()).isSameAs(referralGrant);
        assertThat(revoke.getRelatedPurchase()).isSameAs(purchase);
        verify(memberRepository).save(inviter);
        // ロック順序（会員 ID 昇順）
        var inOrder = inOrder(memberRepository);
        inOrder.verify(memberRepository).findByIdForUpdate(1L);
        inOrder.verify(memberRepository).findByIdForUpdate(2L);
    }

    @Test
    @DisplayName("残高不足：残高の範囲だけ差し引いて 0 で止め、実際に差し引いた額で REVOKE を記録する")
    void revokeStopsAtZero() {
        buyer.setPoints(120);
        ScheduledPointGrant grant = grant(10L, buyer, 300, ScheduledPointGrant.GrantReason.PURCHASE,
            OffsetDateTime.now().minusDays(1));
        stubCancelable(List.of(grant));
        when(grantRepository.cancelIfPending(10L)).thenReturn(0);
        when(grantRepository.markRevokedIfExecuted(10L)).thenReturn(1);

        paymentService.cancelPayment(PURCHASE_ID);

        assertThat(buyer.getPoints()).isZero();
        PointHistory revoke = singleSavedHistory();
        assertThat(revoke.getTransactionType()).isEqualTo(PointHistory.TransactionType.REVOKE);
        assertThat(revoke.getAmount()).isEqualTo(120);
    }

    @Test
    @DisplayName("残高 0：差し引ける額が無いので残高は 0 のまま、REVOKE も残さない")
    void revokeWithZeroBalance() {
        buyer.setPoints(0);
        ScheduledPointGrant grant = grant(10L, buyer, 300, ScheduledPointGrant.GrantReason.PURCHASE,
            OffsetDateTime.now().minusDays(1));
        stubCancelable(List.of(grant));
        when(grantRepository.cancelIfPending(10L)).thenReturn(0);
        when(grantRepository.markRevokedIfExecuted(10L)).thenReturn(1);

        paymentService.cancelPayment(PURCHASE_ID);

        assertThat(buyer.getPoints()).isZero();
        verify(pointHistoryRepository, never()).save(any());
    }

    @Test
    @DisplayName("使用ポイントの返却後に付与ポイントを差し引く（返却 CANCEL → 取り消し REVOKE）")
    void refundThenRevoke() {
        buyer.setPoints(0);
        purchase.setPointsUsed(500);
        ScheduledPointGrant grant = grant(10L, buyer, 300, ScheduledPointGrant.GrantReason.PURCHASE,
            OffsetDateTime.now().minusDays(1));
        stubCancelable(List.of(grant));
        when(grantRepository.cancelIfPending(10L)).thenReturn(0);
        when(grantRepository.markRevokedIfExecuted(10L)).thenReturn(1);

        paymentService.cancelPayment(PURCHASE_ID);

        assertThat(buyer.getPoints()).isEqualTo(200);
        ArgumentCaptor<PointHistory> captor = ArgumentCaptor.forClass(PointHistory.class);
        verify(pointHistoryRepository, times(2)).save(captor.capture());
        assertThat(captor.getAllValues())
            .extracting(PointHistory::getTransactionType, PointHistory::getAmount)
            .containsExactly(
                org.assertj.core.groups.Tuple.tuple(PointHistory.TransactionType.CANCEL, 500),
                org.assertj.core.groups.Tuple.tuple(PointHistory.TransactionType.REVOKE, 300));
    }

    @Test
    @DisplayName("スケジューラとの競合：読み込み時は未実行でも、先に付与が確定していれば差し引く")
    void schedulerExecutedConcurrently() {
        buyer.setPoints(300);
        // 読み込んだ時点では未実行だったが、条件付き更新の時点ではスケジューラが実行確定済み
        ScheduledPointGrant grant = grant(10L, buyer, 300, ScheduledPointGrant.GrantReason.PURCHASE, null);
        stubCancelable(List.of(grant));
        when(grantRepository.cancelIfPending(10L)).thenReturn(0);
        when(grantRepository.markRevokedIfExecuted(10L)).thenReturn(1);

        paymentService.cancelPayment(PURCHASE_ID);

        assertThat(buyer.getPoints()).isZero();
        assertThat(singleSavedHistory().getAmount()).isEqualTo(300);
    }

    @Test
    @DisplayName("二重キャンセル防止：既にキャンセル済みの決済は例外となり、差し引きも行わない")
    void doubleCancelIsRejected() {
        buyer.setPoints(1000);
        purchase.setStatus(Purchase.Status.CANCELED);
        when(purchaseRepository.findByIdForUpdate(PURCHASE_ID)).thenReturn(Optional.of(purchase));

        assertThatThrownBy(() -> paymentService.cancelPayment(PURCHASE_ID))
            .isInstanceOf(IllegalStateException.class);

        assertThat(buyer.getPoints()).isEqualTo(1000);
        verifyNoInteractions(grantRepository, pointHistoryRepository);
        verify(memberRepository, never()).findByIdForUpdate(anyLong());
    }

    @Test
    @DisplayName("二重差し引き防止：付与が既に取り消し済み（更新 0 件）なら差し引かない")
    void alreadyRevokedGrantIsNotDeductedTwice() {
        buyer.setPoints(1000);
        ScheduledPointGrant grant = grant(10L, buyer, 300, ScheduledPointGrant.GrantReason.PURCHASE,
            OffsetDateTime.now().minusDays(1));
        stubCancelable(List.of(grant));
        when(grantRepository.cancelIfPending(10L)).thenReturn(0);
        when(grantRepository.markRevokedIfExecuted(10L)).thenReturn(0);

        paymentService.cancelPayment(PURCHASE_ID);

        assertThat(buyer.getPoints()).isEqualTo(1000);
        verify(pointHistoryRepository, never()).save(any());
    }

    @Test
    @DisplayName("二重キャンセル防止：1回目のキャンセル後、同じ決済を再度キャンセルしても差し引きは1回だけ")
    void secondCancelAfterFirstDoesNothing() {
        buyer.setPoints(1000);
        ScheduledPointGrant grant = grant(10L, buyer, 300, ScheduledPointGrant.GrantReason.PURCHASE,
            OffsetDateTime.now().minusDays(1));
        stubCancelable(List.of(grant));
        when(grantRepository.cancelIfPending(10L)).thenReturn(0);
        when(grantRepository.markRevokedIfExecuted(10L)).thenReturn(1);

        paymentService.cancelPayment(PURCHASE_ID);
        assertThatThrownBy(() -> paymentService.cancelPayment(PURCHASE_ID))
            .isInstanceOf(IllegalStateException.class);

        assertThat(buyer.getPoints()).isEqualTo(700);
        verify(grantRepository, times(1)).markRevokedIfExecuted(10L);
        verify(pointHistoryRepository, times(1)).save(any());
    }

    // ------------------------------------------------------------------

    private void stubCancelable(List<ScheduledPointGrant> grants) {
        when(purchaseRepository.findByIdForUpdate(PURCHASE_ID)).thenReturn(Optional.of(purchase));
        when(purchaseRepository.findTopByMemberAndStatusOrderByPurchasedAtDesc(buyer, Purchase.Status.COMPLETED))
            .thenReturn(Optional.of(purchase));
        when(grantRepository.findByRelatedPurchaseAndIsCanceledFalse(purchase)).thenReturn(grants);
        when(memberRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(buyer));
        when(purchaseRepository.sumCompletedAmountSince(any(), any())).thenReturn(0);
    }

    private PointHistory singleSavedHistory() {
        ArgumentCaptor<PointHistory> captor = ArgumentCaptor.forClass(PointHistory.class);
        verify(pointHistoryRepository).save(captor.capture());
        return captor.getValue();
    }

    private static Member member(Long id, int points) {
        return Member.builder()
            .id(id)
            .memberNo(String.valueOf(10000 + id))
            .name("会員" + id)
            .points(points)
            .build();
    }

    private ScheduledPointGrant grant(Long id, Member member, int amount,
                                      ScheduledPointGrant.GrantReason reason, OffsetDateTime executedAt) {
        return ScheduledPointGrant.builder()
            .id(id)
            .member(member)
            .amount(amount)
            .grantReason(reason)
            .relatedPurchase(purchase)
            .scheduledAt(OffsetDateTime.now().minusDays(2))
            .executedAt(executedAt)
            .build();
    }
}
