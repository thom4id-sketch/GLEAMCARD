import { useRef, useState } from 'react';
import liff from '@line/liff';
import { api } from '../lib/api';

export interface ReferralShareNotice {
  /** 画面に表示するメッセージ */
  text: string;
  /** LINE の共有画面を開けなかった場合に表示する紹介リンク */
  url?: string;
}

/** LINE アプリ内（LIFF ブラウザ）で開かれているか。LIFF 未初期化（モック認証時など）は例外になるため false 扱い */
const isInLineClient = (): boolean => {
  try {
    return liff.isInClient();
  } catch {
    return false;
  }
};

/** LINE の共有画面（送信先選択）を開く URL スキーム。text はパーセントエンコードが必要 */
const buildLineShareUrl = (message: string): string =>
  `https://line.me/R/share?text=${encodeURIComponent(message)}`;

/**
 * 友だち紹介の送信処理（共通）
 * - 送信のたびに新しい招待リンクを発行する（1リンク=1名まで）
 * - LINE アプリ内では LINE の共有画面（https://line.me/R/share）を開き、利用者が送信先を選んで送る。
 *   （shareTargetPicker は iOS 実機で送信先選択画面が上にずれ、✕ が押せないことがあったため使わない）
 *   共有画面での送信完了・キャンセルはアプリ側では検知できない
 * - LINE アプリ外・モック認証時・共有画面を開けなかった場合は、リンクをコピーして画面に表示する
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

      let opened = false;
      if (isInLineClient()) {
        try {
          // LIFF のページを残したまま LINE 内で URL スキームを開く（location.href で遷移させるとミニアプリの画面が失われ得るため）
          liff.openWindow({ url: buildLineShareUrl(message), external: false });
          opened = true;
        } catch {
          opened = false;
        }
      }

      if (opened) {
        // 共有画面での送信・キャンセルは検知できないため、「送信しました」とは表示しない
        setNotice({ text: 'LINEの送信先選択画面を開きました。送り先を選んで送信してください。' });
      } else {
        // LINEアプリ外などで共有画面を開けない場合はリンクを表示してコピーしてもらう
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
