import { useRef, useState } from 'react';
import liff from '@line/liff';
import { api } from '../lib/api';

export interface ReferralShareNotice {
  /** 画面に表示するメッセージ */
  text: string;
  /** LINE の友だち選択が使えなかった場合に表示する紹介リンク */
  url?: string;
}

/** LINE の友だち選択（shareTargetPicker）が使えるか。LIFF 未初期化（モック認証時など）は例外になるため false 扱い */
const canUseShareTargetPicker = (): boolean => {
  try {
    return liff.isApiAvailable('shareTargetPicker');
  } catch {
    return false;
  }
};

/**
 * ページ（document）のスクロール位置を先頭へ戻す。
 * iOS の LIFF WebView では、ページがスクロールした状態で shareTargetPicker を開くと
 * ネイティブの送信先選択画面が上にずれて表示されることがあるため、開く直前に呼ぶ。
 * 画面内のスクロール領域（overflow-y-auto の要素）は document のスクロール位置に影響しないため、
 * 利用者の見ている位置が飛ばないよう対象外とする。
 * スクロール位置を変更した場合は、反映を待つため 1 フレーム待機する。
 */
const resetDocumentScroll = async (): Promise<void> => {
  const scrolled =
    window.scrollX !== 0 ||
    window.scrollY !== 0 ||
    document.documentElement.scrollTop !== 0 ||
    document.body.scrollTop !== 0;
  if (!scrolled) return;
  window.scrollTo(0, 0);
  document.documentElement.scrollTop = 0;
  document.body.scrollTop = 0;
  // requestAnimationFrame が呼ばれない状況（非表示中など）でも止まらないよう、タイマーでも解決する
  await new Promise<void>(resolve => {
    requestAnimationFrame(() => resolve());
    setTimeout(resolve, 100);
  });
};

/**
 * 友だち紹介の送信処理（共通）
 * - 送信のたびに新しい招待リンクを発行する（1リンク=1名まで）
 * - LINE の友だち選択で送信。使えない環境ではリンクをコピーして画面に表示する
 * @param buildMessage 招待リンクを受け取り、送信するメッセージ本文を返す関数
 */
export const useReferralShare = (buildMessage: (url: string) => string) => {
  const [sharing, setSharing] = useState(false);
  const [notice, setNotice] = useState<ReferralShareNotice | null>(null);
  // 連打による二重発行を防ぐ（state の反映を待たずに判定する）
  const sharingRef = useRef(false);

  const share = async () => {
    if (sharingRef.current) return;
    sharingRef.current = true;
    setSharing(true);
    setNotice(null);
    try {
      // 紹介リンクは1リンク=1名まで。送信のたびに新しいリンクを発行する
      const { url } = await api.get<{ invitationId: number; url: string }>('/api/me/invite-link');
      const message = buildMessage(url);

      if (canUseShareTargetPicker()) {
        // 送信先選択画面の表示位置がずれないよう、開く直前にページのスクロールを先頭へ戻す
        await resetDocumentScroll();
        const result = await liff.shareTargetPicker(
          [{ type: 'text', text: message }],
          { isMultiple: false },
        );
        if (result) {
          setNotice({ text: '紹介メッセージを送信しました。' });
        } else {
          setNotice({ text: '送信をキャンセルしました。' });
        }
      } else {
        // LINEアプリ外などで友だち選択が使えない場合はリンクを表示してコピーしてもらう
        try {
          await navigator.clipboard.writeText(url);
          setNotice({ text: '紹介リンクをコピーしました。お友だちに送ってください。', url });
        } catch {
          setNotice({ text: '下記の紹介リンクをお友だちに送ってください。', url });
        }
      }
    } catch (e) {
      setNotice({ text: e instanceof Error ? e.message : '紹介リンクの作成に失敗しました。' });
    } finally {
      sharingRef.current = false;
      setSharing(false);
    }
  };

  return {
    /** 送信処理中か */
    sharing,
    /** 送信結果のお知らせ（url があればコピー fallback 時の紹介リンク） */
    notice,
    /** コピー fallback 時に表示する紹介リンク */
    fallbackUrl: notice?.url,
    /** 紹介リンクを発行して送信する */
    share,
    /** お知らせを消す */
    clearNotice: () => setNotice(null),
  };
};
