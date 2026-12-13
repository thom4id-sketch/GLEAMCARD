package com.gleam.app.scheduler;

import com.gleam.app.entity.Member;
import com.gleam.app.entity.PointHistory;
import com.gleam.app.entity.ScheduledPointGrant;
import com.gleam.app.repository.MemberRepository;
import com.gleam.app.repository.PointHistoryRepository;
import com.gleam.app.repository.ScheduledPointGrantRepository;
import com.gleam.app.service.MemberService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

@Component
@RequiredArgsConstructor
@Slf4j
public class PointScheduler {

    private final ScheduledPointGrantRepository grantRepository;
    private final PointHistoryRepository pointHistoryRepository;
    private final MemberRepository memberRepository;
    private final MemberService memberService;

    /**
     * 毎時0分：ポイント付与スケジュール実行。
     * 決済取り消しとの競合対策として、付与スケジュール行を条件付き更新で実行確定できたものだけ付与する
     * （取り消し側が先にキャンセルしていれば 0 件となり付与しない）。
     * ロック順序は取り消し処理と揃えて「付与スケジュール行（ID 昇順）→ 会員行（ID 昇順）」とする。
     */
    @Scheduled(cron = "0 0 * * * *")
    @Transactional
    public void executeScheduledGrants() {
        OffsetDateTime now = OffsetDateTime.now();
        List<ScheduledPointGrant> pending = grantRepository.findPendingGrants(now);
        if (pending.isEmpty()) return;

        log.info("Executing {} scheduled point grant(s)", pending.size());

        List<ScheduledPointGrant> claimed = new ArrayList<>();
        for (ScheduledPointGrant grant : pending) {
            if (grantRepository.markExecutedIfPending(grant.getId(), now) > 0) {
                claimed.add(grant);
            } else {
                log.info("Skip scheduled point grant {} (already executed or canceled)", grant.getId());
            }
        }
        claimed.sort(Comparator.comparing((ScheduledPointGrant g) -> g.getMember().getId())
            .thenComparing(ScheduledPointGrant::getId));

        for (ScheduledPointGrant grant : claimed) {
            Member member = memberRepository.findByIdForUpdate(grant.getMember().getId())
                .orElseThrow(() -> new IllegalStateException("会員が見つかりません: " + grant.getMember().getId()));
            member.setPoints(member.getPoints() + grant.getAmount());
            memberRepository.save(member);

            pointHistoryRepository.save(PointHistory.builder()
                .member(member)
                .amount(grant.getAmount())
                .transactionType(PointHistory.TransactionType.GRANT)
                .description(grant.getGrantReason() == ScheduledPointGrant.GrantReason.PURCHASE
                    ? "商品購入ポイント付与"
                    : "お友達紹介特典")
                .relatedPurchase(grant.getRelatedPurchase())
                .relatedGrant(grant)
                .build());
        }
    }

    /**
     * 毎日00:05：ポイント失効チェック。
     * 通常会員は最終購入から3年、Platinum / Diamond は4年で失効。
     */
    @Scheduled(cron = "0 5 0 * * *")
    @Transactional
    public void checkPointExpiry() {
        OffsetDateTime now = OffsetDateTime.now();
        // 通常3年失効（Platinum / Diamond 以外）
        List<Member> expiredNormal = memberRepository.findMembersWithExpiredPoints(now.minusYears(3))
            .stream()
            .filter(m -> !m.getRank().hasExtendedPointExpiry())
            .toList();
        // Platinum / Diamond は4年失効
        List<Member> expiredPlatinum = memberRepository.findMembersWithExpiredPoints(now.minusYears(4))
            .stream()
            .filter(m -> m.getRank().hasExtendedPointExpiry())
            .toList();

        for (Member member : java.util.stream.Stream.concat(expiredNormal.stream(), expiredPlatinum.stream()).toList()) {
            int expiredPoints = member.getPoints();
            if (expiredPoints <= 0) continue;

            pointHistoryRepository.save(PointHistory.builder()
                .member(member)
                .amount(expiredPoints)
                .transactionType(PointHistory.TransactionType.EXPIRE)
                .description("ポイント失効（有効期限超過）")
                .build());

            member.setPoints(0);
            memberRepository.save(member);
            log.info("Expired {} points for member {}", expiredPoints, member.getMemberNo());
        }
    }

    /** 毎年1/1 00:10：会員ランクリセット（ランクキープ適用） */
    @Scheduled(cron = "0 10 0 1 1 *", zone = "Asia/Tokyo")
    public void resetAnnualRank() {
        memberService.runAnnualRankReset();
    }
}
