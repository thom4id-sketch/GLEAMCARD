package com.gleam.app.repository;

import com.gleam.app.entity.Purchase;
import com.gleam.app.entity.ScheduledPointGrant;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.OffsetDateTime;
import java.util.List;

public interface ScheduledPointGrantRepository extends JpaRepository<ScheduledPointGrant, Long> {

    @Query("SELECT g FROM ScheduledPointGrant g WHERE g.scheduledAt <= :now AND g.executedAt IS NULL AND g.isCanceled = false ORDER BY g.id")
    List<ScheduledPointGrant> findPendingGrants(@Param("now") OffsetDateTime now);

    List<ScheduledPointGrant> findByRelatedPurchaseAndIsCanceledFalse(Purchase purchase);

    // ---- PointScheduler と決済取り消しの競合対策（条件付き更新で行単位に原子化）----
    // いずれも更新件数を返す。0 件なら他方の処理が先に状態を変えている。
    // 同じ行への更新は行ロックで直列化され、待たされた側は確定後の値で条件を再評価する。

    /** 付与実行の確定：未実行かつ未キャンセルのときだけ executedAt を立てる */
    @Modifying
    @Query("UPDATE ScheduledPointGrant g SET g.executedAt = :now WHERE g.id = :id AND g.executedAt IS NULL AND g.isCanceled = false")
    int markExecutedIfPending(@Param("id") Long id, @Param("now") OffsetDateTime now);

    /** 付与前の取り消し：未実行かつ未キャンセルのときだけキャンセルする */
    @Modifying
    @Query("UPDATE ScheduledPointGrant g SET g.isCanceled = true WHERE g.id = :id AND g.executedAt IS NULL AND g.isCanceled = false")
    int cancelIfPending(@Param("id") Long id);

    /**
     * 付与後の取り消し：実行済みかつ未取り消しのときだけ is_canceled を立てる（二重差し引き防止）。
     * 実行済みの付与で is_canceled = true は「付与後に取り消してポイントを差し引いた」ことを表す。
     */
    @Modifying
    @Query("UPDATE ScheduledPointGrant g SET g.isCanceled = true WHERE g.id = :id AND g.executedAt IS NOT NULL AND g.isCanceled = false")
    int markRevokedIfExecuted(@Param("id") Long id);
}
