import { useCallback, useEffect, useState } from 'react';
import { ArrowRight, X } from 'lucide-react';
import { useAuth } from '../../context/AuthContext';
import { api } from '../../lib/api';
import { useReferralShare } from '../../hooks/useReferralShare';
import { buildDiamondReferralMessage, DIAMOND_REFERRAL_DISCOUNT } from '../../lib/referralMessages';

const REFERRAL_DISCOUNT = DIAMOND_REFERRAL_DISCOUNT; // ご紹介された方の特典（%OFF）
/** ページ背景色（ヘッダーのロゴ画像の背景色と揃える。変更時は Tailwind クラス側の bg-[#1c1c1c] も合わせる） */
const PAGE_BG = '#1c1c1c';

interface Props {
  /** 右上の「✕」押下時（通常の会員画面へ切り替える） */
  onClose: () => void;
}

/** ダイヤモンド会員専用ページ（ログイン直後に表示。✕ で通常の会員画面へ） */
export const DiamondMemberPage = ({ onClose }: Props) => {
  const { currentUser } = useAuth();
  const [referralCount, setReferralCount] = useState<number | null>(null);

  const loadReferrals = useCallback(async () => {
    try {
      const res = await api.get<{ referralCount: number }>('/api/me/referrals');
      setReferralCount(res.referralCount);
    } catch {
      setReferralCount(0);
    }
  }, []);

  // 表示中はブラウザ本体の背景も黒にし、画面下部の余白やバウンス時に白地が見えないようにする
  useEffect(() => {
    const prevBody = document.body.style.backgroundColor;
    const prevHtml = document.documentElement.style.backgroundColor;
    document.body.style.backgroundColor = PAGE_BG;
    document.documentElement.style.backgroundColor = PAGE_BG;
    return () => {
      document.body.style.backgroundColor = prevBody;
      document.documentElement.style.backgroundColor = prevHtml;
    };
  }, []);

  useEffect(() => {
    loadReferrals();
    // 友だちが登録を済ませて戻ってきた時に数字を更新する
    const onVisible = () => { if (document.visibilityState === 'visible') loadReferrals(); };
    document.addEventListener('visibilitychange', onVisible);
    return () => document.removeEventListener('visibilitychange', onVisible);
  }, [loadReferrals]);

  const { sharing, notice, share: handleShare } = useReferralShare(buildDiamondReferralMessage);

  return (
    // ページ自体は画面の高さに固定してスクロールさせず、内容が収まらない場合は main の内側だけをスクロールする
    // （以前の shareTargetPicker 方式で、ページがスクロールした状態だと iOS で送信先選択画面が上にずれたことへの対策。
    //   現在は LINE 共有 URL で送信しているが、ページ全体が動かない方が表示が安定するため維持している）
    // 下端やバウンス時に白地が見えないよう、html / body の背景も黒にしている（上の useEffect）
    // 上端はセーフエリア分の余白を確保し、✕ がステータスバー等に重ならないようにする
    <div className="h-[100dvh] overflow-hidden max-w-md mx-auto bg-[#1c1c1c] text-white font-sans flex flex-col pt-[env(safe-area-inset-top)]">
      {/* ヘッダー */}
      <header className="shrink-0 flex items-center justify-between px-5 h-12 border-b border-white/10">
        <span className="text-[11px] tracking-widest text-white/60">会員ページ</span>
        <img src="/gleam-logo-dark.png" alt="GLEAM" className="h-[18px] w-auto select-none" draggable={false} />
        <button
          type="button"
          onClick={onClose}
          aria-label="通常の会員画面へ"
          className="w-[4.5em] h-full flex items-center justify-end text-white/80 hover:text-white active:text-white/60 transition -mr-2 pr-2"
        >
          <X className="w-6 h-6" strokeWidth={1.25} />
        </button>
      </header>

      {/* 1画面に収めるため、縦方向は flex で配分し、余った分は線画の上下に寄せる */}
      {/* 小さい端末で収まらない場合は、内側の div が縮まずに main 内でスクロールする */}
      <main className="flex-1 min-h-0 overflow-y-auto overscroll-y-contain flex flex-col">
        <div className="grow shrink-0 flex flex-col items-center px-6 pt-5 pb-[calc(1.25rem+env(safe-area-inset-bottom))]">
          {/* タイトル */}
          <p className="text-[10px] tracking-[0.5em] text-white/60 uppercase mb-2 pl-[0.5em]">Diamond Member</p>
          <h1 className="text-[22px] font-bold tracking-[0.25em] pl-[0.25em] mb-2">ダイヤモンド会員</h1>
          <p className="text-xs tracking-widest text-white/70">{currentUser?.name} 様</p>

          {/* ダイヤモンドの線画（高さは画面サイズに連動） */}
          <div className="relative shrink-0 aspect-square my-auto py-2 h-[clamp(120px,24dvh,200px)]">
            <div className="absolute inset-[12%] rounded-full bg-white/[0.06] blur-3xl" aria-hidden="true" />
            <svg viewBox="0 0 200 200" className="relative w-full h-full" fill="none" stroke="#ffffff" strokeWidth="1.6" strokeLinejoin="round" aria-hidden="true">
              {/* 上面 */}
              <polygon points="50,50 150,50 180,90 20,90" fill="#2a2a2a" />
              <polygon points="50,50 80,90 20,90" fill="#3a3a3a" />
              <polygon points="80,50 100,90 80,90" fill="#1f1f1f" />
              <polygon points="80,50 120,50 100,90" fill="#4a4a4a" />
              <polygon points="120,50 120,90 100,90" fill="#1f1f1f" />
              <polygon points="150,50 180,90 120,90" fill="#3a3a3a" />
              <polygon points="50,50 80,50 80,90" fill="#2a2a2a" />
              <polygon points="120,50 150,50 120,90" fill="#2a2a2a" />
              {/* 下面 */}
              <polygon points="20,90 180,90 100,180" fill="#2f2f2f" />
              <polygon points="20,90 60,90 100,180" fill="#454545" />
              <polygon points="60,90 100,90 100,180" fill="#333333" />
              <polygon points="100,90 140,90 100,180" fill="#3d3d3d" />
              <polygon points="140,90 180,90 100,180" fill="#272727" />
              {/* きらめき */}
              <g strokeWidth="1.6" strokeLinecap="round">
                <line x1="170" y1="28" x2="170" y2="44" />
                <line x1="162" y1="36" x2="178" y2="36" />
                <line x1="28" y1="104" x2="28" y2="118" />
                <line x1="21" y1="111" x2="35" y2="111" />
              </g>
            </svg>
          </div>

          {/* 紹介数・特典（購入人数は管理者の会員別画面でのみ表示） */}
          <div className="w-full shrink-0 grid grid-cols-2 border border-white/40 mb-4">
            <div className="py-5 px-3 text-center border-r border-white/40">
              <p className="text-[10px] tracking-widest text-white/70 mb-2">現在までの紹介数</p>
              <p className="font-mono leading-none">
                <span className="text-4xl font-light">{referralCount ?? '–'}</span>
                <span className="text-xs ml-1 tracking-widest">名</span>
              </p>
            </div>
            <div className="py-5 px-3 text-center">
              <p className="text-[10px] tracking-widest text-white/70 mb-2">ご紹介された方の特典</p>
              <p className="font-mono leading-none">
                <span className="text-4xl font-light">{REFERRAL_DISCOUNT}</span>
                <span className="text-xs ml-1 tracking-widest">% OFF</span>
              </p>
            </div>
          </div>

          <p className="shrink-0 text-[11px] leading-relaxed tracking-wider text-white/70 text-center mb-4">
            ご紹介されたお友だちは、初回のお買い物が{REFERRAL_DISCOUNT}%OFFになります。
          </p>

          {notice && (
            <div className="w-full shrink-0 border border-white/30 bg-white/5 px-4 py-2 mb-3 text-center">
              <p className="text-[11px] tracking-wider text-white/90">{notice.text}</p>
              {notice.url && (
                <p className="mt-1 text-[10px] font-mono tracking-wider text-white/70 break-all select-all">{notice.url}</p>
              )}
            </div>
          )}

          {/* 友だちに紹介する */}
          <button
            type="button"
            onClick={handleShare}
            disabled={sharing}
            className="w-full shrink-0 bg-white text-[#1c1c1c] py-4 flex items-center justify-center gap-3 text-base font-bold tracking-[0.2em] pl-[0.2em] hover:bg-white/90 active:bg-white/80 transition disabled:opacity-60"
          >
            {sharing ? 'リンクを作成中...' : '友だちに紹介する'}
            {!sharing && <ArrowRight className="w-5 h-5" strokeWidth={1.5} />}
          </button>
        </div>
      </main>
    </div>
  );
};
