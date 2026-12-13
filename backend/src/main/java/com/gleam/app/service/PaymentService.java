package com.gleam.app.service;

import com.gleam.app.dto.payment.PaymentHistoryItem;
import com.gleam.app.dto.payment.ProcessPaymentRequest;
import com.gleam.app.dto.payment.ProcessPaymentResponse;
import com.gleam.app.entity.*;
import com.gleam.app.repository.*;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/**
 * 決済処理サービス。
 *
 * 【友達紹介ポイント不正獲得防止】
 * - 紹介ポイントは invitation.canScheduleReferralPoints()（status==REGISTERED）のときのみ発生。
 * - 決済取り消し時、クーポンを未使用に戻しても invitation.status は PURCHASED のまま維持。
 * - 招待者1人につき月 MONTHLY_REFERRAL_LIMIT 件を上限とする。
 *
 * 【紹介の購入人数カウント】
 * - 紹介クーポン利用時に invitation.couponPurchase へその購入を記録し、
 *   購入がキャンセルされたら null に戻す（＝カウント無効）。上記の status とは独立。
 */
@Service
@RequiredArgsConstructor
@Transactional
public class PaymentService {

    private static final int MONTHLY_REFERRAL_LIMIT = 10;

    private final MemberRepository memberRepository;
    private final StoreRepository storeRepository;
    private final CouponRepository couponRepository;
    private final PurchaseRepository purchaseRepository;
    private final ScheduledPointGrantRepository grantRepository;
    private final PointHistoryRepository pointHistoryRepository;
    private final FriendInvitationRepository friendInvitationRepository;

    public ProcessPaymentResponse processPayment(ProcessPaymentRequest req) {
        OffsetDateTime now = OffsetDateTime.now();

        // --- エンティティ取得 ---
        Member member = memberRepository.findByMemberNo(req.memberNo())
            .orElseThrow(() -> new IllegalArgumentException("会員が見つかりません: " + req.memberNo()));
        Store store = storeRepository.findById(req.storeId())
            .orElseThrow(() -> new IllegalArgumentException("店舗が見つかりません: " + req.storeId()));

        // --- バリデーション ---
        if (req.pointsUsed() > member.getPoints()) {
            throw new IllegalArgumentException("利用可能ポイントを超えています");
        }

        Coupon coupon = null;
        if (req.couponId() != null) {
            coupon = couponRepository.findById(req.couponId())
                .orElseThrow(() -> new IllegalArgumentException("クーポンが見つかりません: " + req.couponId()));
            if (coupon.getIsUsed()) {
                throw new IllegalArgumentException("このクーポンは既に使用済みです");
            }
            if (!coupon.getMember().getId().equals(member.getId())) {
                throw new IllegalArgumentException("このクーポンは利用できません");
            }
        }

        // --- 付与ポイント計算（クーポン割引前の税込み金額を基準）---
        // クーポン利用の有無によらず付与ポイントは変わらない
        int taxExcludedAmount = req.amount() * 10 / 11;
        // 10の位に切り捨て（1の位は切り捨て）
        int pointsToGrant = (int) Math.floor(taxExcludedAmount * member.getRank().getPointRate() / 10) * 10;

        // --- Purchase 登録 ---
        Purchase purchase = purchaseRepository.save(Purchase.builder()
            .member(member)
            .store(store)
            .amount(req.amount())
            .pointsUsed(req.pointsUsed())
            .pointsToGrant(pointsToGrant)
            .coupon(coupon)
            .purchasedAt(now)
            .status(Purchase.Status.COMPLETED)
            .build());

        // --- ポイント使用処理 ---
        if (req.pointsUsed() > 0) {
            member.setPoints(member.getPoints() - req.pointsUsed());
            pointHistoryRepository.save(PointHistory.builder()
                .member(member)
                .amount(req.pointsUsed())
                .transactionType(PointHistory.TransactionType.USE)
                .description("商品購入での使用（%s）".formatted(store.getName()))
                .relatedPurchase(purchase)
                .build());
        }

        // --- ポイント付与スケジュール（72時間後）---
        grantRepository.save(ScheduledPointGrant.builder()
            .member(member)
            .amount(pointsToGrant)
            .grantReason(ScheduledPointGrant.GrantReason.PURCHASE)
            .relatedPurchase(purchase)
            .scheduledAt(now.plusHours(72))
            .build());

        // --- クーポン使用処理 ---
        if (coupon != null) {
            coupon.setIsUsed(true);
            coupon.setUsedAt(now);
            couponRepository.save(coupon);

            if (coupon.getCouponType() == Coupon.CouponType.FRIEND
                    && coupon.getInvitation() != null) {
                processFriendReferral(coupon.getInvitation(), purchase, now);
            }
        }

        // --- 3年ローリングウィンドウで購入額集計・ランク判定 ---
        // ウィンドウ: (当年 - 2)/1/1 〜 当年/12/31（例: 2026年なら2024/1/1〜2026/12/31）
        int currentYear = LocalDate.now().getYear();
        OffsetDateTime windowStart = OffsetDateTime.of(currentYear - 2, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC);

        // 完了済み購入額（税込み合計）を集計 ※今回の購入はsave済みなので既に含まれている
        int rawSum = purchaseRepository.sumCompletedAmountSince(member, windowStart);
        int newTaxExcluded = rawSum * 10 / 11;
        member.setAnnualPurchaseAmount(newTaxExcluded);
        member.setLastPurchaseAt(now);

        Member.Rank oldRank = member.getRank();
        Member.Rank newRank = Member.Rank.fromThreeYearPurchase(newTaxExcluded);
        boolean rankChanged = newRank.ordinal() > oldRank.ordinal();
        if (rankChanged) {
            // 取り消し時に元へ戻せるよう、上がる前のランク情報を購入記録に残す
            purchase.setRankBefore(oldRank);
            purchase.setRankAfter(newRank);
            purchase.setRankExpiresAtBefore(member.getRankExpiresAt());
            purchase.setRankKeepUntilBefore(member.getRankKeepUntil());
            purchaseRepository.save(purchase);

            member.setRank(newRank);
            member.setRankExpiresAt(LocalDate.of(currentYear, 12, 31));
            // Platinum 昇格時はランクキープ期限を翌年末に設定
            if (newRank == Member.Rank.PLATINUM) {
                member.setRankKeepUntil(LocalDate.of(currentYear + 1, 12, 31));
            }
        }

        memberRepository.save(member);

        return new ProcessPaymentResponse(purchase.getId(), pointsToGrant, rankChanged, newRank.name());
    }

    /**
     * 友達紹介クーポン使用時の処理。
     * invitation.status が REGISTERED のときのみ招待者へポイントをスケジュールする。
     */
    private void processFriendReferral(FriendInvitation invitation, Purchase purchase, OffsetDateTime now) {
        // 購入人数のカウント用に、クーポンを利用した購入を記録する
        // （キャンセル後の再利用時も記録し直す。紹介ポイントの判定とは独立）
        invitation.setCouponPurchase(purchase);
        friendInvitationRepository.save(invitation);

        if (!invitation.canScheduleReferralPoints()) return;

        // 月次上限チェック
        OffsetDateTime startOfMonth = now.toLocalDate()
            .withDayOfMonth(1).atStartOfDay().atOffset(now.getOffset());
        long rewardedThisMonth = friendInvitationRepository
            .countReferralRewardsEarnedSince(invitation.getInviter(), startOfMonth);

        if (rewardedThisMonth < MONTHLY_REFERRAL_LIMIT) {
            grantRepository.save(ScheduledPointGrant.builder()
                .member(invitation.getInviter())
                .amount(1000)
                .grantReason(ScheduledPointGrant.GrantReason.FRIEND_REFERRAL)
                .relatedPurchase(purchase)
                .scheduledAt(now.plusDays(7))
                .build());
        }

        // status を PURCHASED に更新（決済取り消しがあっても REGISTERED には戻さない）
        invitation.setStatus(FriendInvitation.Status.PURCHASED);
        invitation.setPurchasedAt(now);
        friendInvitationRepository.save(invitation);
    }

    /**
     * 決済取り消し。
     *
     * 【付与ポイントの取り消しと競合対策】
     * - 購入行を排他ロックして状態を確認するため、同じ決済の同時取り消しは直列化され二重処理されない。
     * - 付与スケジュールは条件付き更新で「付与前キャンセル」か「付与後の取り消し」かを確定する。
     *   PointScheduler も同じ行を条件付き更新で実行確定するため、どちらか一方だけが成立する。
     * - 実行済みの付与は対象会員（紹介ポイントは招待者）の残高から差し引く。残高不足時は 0 で止める。
     * - ロック順序は PointScheduler と揃えて「付与スケジュール行 → 会員行（ID 昇順）」とする。
     */
    public void cancelPayment(Long purchaseId) {
        Purchase purchase = purchaseRepository.findByIdForUpdate(purchaseId)
            .orElseThrow(() -> new IllegalArgumentException("決済が見つかりません: " + purchaseId));

        if (purchase.getStatus() == Purchase.Status.CANCELED) {
            throw new IllegalStateException("この決済は既にキャンセルされています");
        }

        // 最新の完了済み決済のみキャンセル可能
        Purchase latest = purchaseRepository
            .findTopByMemberAndStatusOrderByPurchasedAtDesc(purchase.getMember(), Purchase.Status.COMPLETED)
            .orElseThrow(() -> new IllegalStateException("キャンセル対象の決済が見つかりません"));

        if (!latest.getId().equals(purchaseId)) {
            throw new IllegalStateException("最新の決済のみキャンセル可能です");
        }

        OffsetDateTime now = OffsetDateTime.now();

        // 1. ステータス更新
        purchase.setStatus(Purchase.Status.CANCELED);
        purchase.setCanceledAt(now);
        purchaseRepository.save(purchase);

        // 付与スケジュールの確定（会員行より先にロックする）
        // 付与前のものはキャンセルし、付与済みのものは差し引き対象として取り出す
        List<ScheduledPointGrant> grantsToRevoke = claimGrantsForCancel(purchase);

        // 残高を変更する会員を ID 昇順で排他ロックして最新の状態を読む
        Map<Long, Member> lockedMembers = lockMembers(purchase.getMember().getId(), grantsToRevoke);
        Member member = lockedMembers.get(purchase.getMember().getId());

        // 2. ポイント返却
        if (purchase.getPointsUsed() > 0) {
            member.setPoints(member.getPoints() + purchase.getPointsUsed());
            pointHistoryRepository.save(PointHistory.builder()
                .member(member)
                .amount(purchase.getPointsUsed())
                .transactionType(PointHistory.TransactionType.CANCEL)
                .description("決済キャンセルのためポイント返却")
                .relatedPurchase(purchase)
                .build());
        }

        // 3. クーポンを未使用に戻す（invitation.status は維持）
        if (purchase.getCoupon() != null) {
            Coupon coupon = purchase.getCoupon();
            coupon.setIsUsed(false);
            coupon.setUsedAt(null);
            couponRepository.save(coupon);
            // FriendInvitation.status は PURCHASED のまま → 再使用しても紹介ポイント発生しない

            // 購入人数のカウントは無効にする（この購入を記録している場合のみ）
            FriendInvitation invitation = coupon.getInvitation();
            if (invitation != null
                    && invitation.getCouponPurchase() != null
                    && invitation.getCouponPurchase().getId().equals(purchase.getId())) {
                invitation.setCouponPurchase(null);
                friendInvitationRepository.save(invitation);
            }
        }

        // 4. 付与済みポイントの差し引き（返却後の残高から差し引く。紹介ポイントは招待者から）
        for (ScheduledPointGrant grant : grantsToRevoke) {
            revokeGrantedPoints(lockedMembers.get(grant.getMember().getId()), grant, purchase);
        }
        lockedMembers.values().stream()
            .filter(m -> !m.getId().equals(member.getId()))
            .forEach(memberRepository::save);

        // 5. キャンセル後の3年間合計を再集計
        int cancelYear = LocalDate.now().getYear();
        OffsetDateTime cancelWindowStart = OffsetDateTime.of(cancelYear - 2, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC);
        int rawSumAfterCancel = purchaseRepository.sumCompletedAmountSince(member, cancelWindowStart);
        member.setAnnualPurchaseAmount(rawSumAfterCancel * 10 / 11);

        // 6. この購入でランクが上がっていた場合は、上がる前のランクに戻す
        revertRankUp(member, purchase);

        memberRepository.save(member);
    }

    /**
     * 取り消す購入に紐づく付与スケジュールを ID 昇順で確定する。
     * - 未実行なら条件付き更新でキャンセル（PointScheduler の実行確定と排他）
     * - 実行済みなら条件付き更新で取り消し済みにし、差し引き対象として返す
     * どちらの更新も 0 件なら、既に他の処理で取り消し済みなので何もしない。
     */
    private List<ScheduledPointGrant> claimGrantsForCancel(Purchase purchase) {
        List<ScheduledPointGrant> toRevoke = new ArrayList<>();
        List<ScheduledPointGrant> grants = grantRepository.findByRelatedPurchaseAndIsCanceledFalse(purchase)
            .stream()
            .sorted(Comparator.comparing(ScheduledPointGrant::getId))
            .toList();
        for (ScheduledPointGrant grant : grants) {
            if (grantRepository.cancelIfPending(grant.getId()) > 0) continue;
            if (grantRepository.markRevokedIfExecuted(grant.getId()) > 0) {
                toRevoke.add(grant);
            }
        }
        return toRevoke;
    }

    /** 購入者と差し引き対象の会員を ID 昇順で排他ロックして取得する */
    private Map<Long, Member> lockMembers(Long purchaserId, List<ScheduledPointGrant> grantsToRevoke) {
        TreeSet<Long> ids = new TreeSet<>();
        ids.add(purchaserId);
        grantsToRevoke.forEach(g -> ids.add(g.getMember().getId()));

        Map<Long, Member> locked = new LinkedHashMap<>();
        for (Long id : ids) {
            locked.put(id, memberRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new IllegalStateException("会員が見つかりません: " + id)));
        }
        return locked;
    }

    /**
     * 付与済みポイントを差し引く。残高が不足する場合は残高の範囲だけ差し引き、0 未満にしない。
     * 実際に差し引いた額で REVOKE 履歴を残す（差し引けた額が 0 のときは履歴を残さない）。
     */
    private void revokeGrantedPoints(Member target, ScheduledPointGrant grant, Purchase purchase) {
        int balance = Math.max(target.getPoints(), 0);
        int deducted = Math.min(balance, grant.getAmount());
        if (deducted <= 0) return;

        target.setPoints(target.getPoints() - deducted);
        pointHistoryRepository.save(PointHistory.builder()
            .member(target)
            .amount(deducted)
            .transactionType(PointHistory.TransactionType.REVOKE)
            .description(grant.getGrantReason() == ScheduledPointGrant.GrantReason.FRIEND_REFERRAL
                ? "紹介先の決済キャンセルのため紹介特典を取り消し"
                : "決済キャンセルのため付与ポイントを取り消し")
            .relatedPurchase(purchase)
            .relatedGrant(grant)
            .build());
    }

    /**
     * 取り消した購入でランクが上がっていた場合、購入前のランク・有効期限・ランクキープ期限に戻す。
     * 取り消せるのは常に最新の購入なので、連続して取り消しても1段ずつ正しく戻る。
     * 次の場合は戻さない：
     * - ダイヤモンド会員（管理者操作でのみ変更するランク）
     * - 購入後に年次リセット等でランクが変わっている（現在のランクが購入直後のランクと異なる）
     * - ランク情報の記録が無い、この仕組みの導入前の購入
     */
    private void revertRankUp(Member member, Purchase purchase) {
        if (!purchase.causedRankUp()) return;
        if (member.isDiamond()) return;
        if (member.getRank() != purchase.getRankAfter()) return;

        member.setRank(purchase.getRankBefore());
        member.setRankExpiresAt(purchase.getRankExpiresAtBefore());
        member.setRankKeepUntil(purchase.getRankKeepUntilBefore());
    }

    @Transactional(readOnly = true)
    public Page<PaymentHistoryItem> getPaymentHistory(Long memberId, String name, boolean exact, int page, int size) {
        PageRequest pageable = PageRequest.of(page, size);

        // 会員IDが指定された場合はその会員の履歴のみ（名前検索は無視）
        if (memberId != null) {
            Member member = memberRepository.findById(memberId)
                .orElseThrow(() -> new IllegalArgumentException("会員が見つかりません: " + memberId));
            return purchaseRepository
                .findByMemberOrderByPurchasedAtDesc(member, pageable)
                .map(PaymentHistoryItem::from);
        }

        if (name != null && !name.isBlank()) {
            Page<Purchase> result = exact
                ? purchaseRepository.findByMemberNameOrderByPurchasedAtDesc(name, pageable)
                : purchaseRepository.findByMemberNameContainingOrderByPurchasedAtDesc(name, pageable);
            return result.map(PaymentHistoryItem::from);
        }
        return purchaseRepository
            .findAllByOrderByPurchasedAtDesc(pageable)
            .map(PaymentHistoryItem::from);
    }
}
