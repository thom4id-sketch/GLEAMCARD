import { Fragment, useEffect } from 'react';
import { ArrowRight, ChevronDown, ChevronRight, X } from 'lucide-react';
import { useReferralShare } from '../../hooks/useReferralShare';
import { buildStandardReferralMessage } from '../../lib/referralMessages';

const PAGE_BG = '#ffffff';

const STEPS = [
  'お友だちに\n紹介する',
  'お友だちが\nマイページ登録',
  'お友だちが\n当店をご利用',
];

interface Props {
  /** 右上の「✕」押下時（通常の会員画面へ切り替える） */
  onClose: () => void;
}

/** ギフトボックスの線画 */
const GiftIllustration = () => (
  <svg
    viewBox="0 0 120 120"
    className="w-full h-full"
    fill="none"
    stroke="#4a4a4a"
    strokeWidth="1.4"
    strokeLinejoin="round"
    strokeLinecap="round"
    aria-hidden="true"
  >
    {/* 箱 */}
    <rect x="26" y="60" width="68" height="44" />
    {/* ふた */}
    <rect x="20" y="44" width="80" height="16" />
    {/* リボン（縦） */}
    <line x1="55" y1="44" x2="55" y2="104" />
    <line x1="65" y1="44" x2="65" y2="104" />
    {/* 蝶結び */}
    <path d="M60 44 C52 32 36 26 36 35 C36 42 50 44 60 44 Z" />
    <path d="M60 44 C68 32 84 26 84 35 C84 42 70 44 60 44 Z" />
    <path d="M57 44 L50 54" />
    <path d="M63 44 L70 54" />
    {/* きらめき */}
    <line x1="98" y1="22" x2="98" y2="32" />
    <line x1="93" y1="27" x2="103" y2="27" />
    <line x1="18" y1="28" x2="18" y2="36" />
    <line x1="14" y1="32" x2="22" y2="32" />
  </svg>
);

/** お友だち紹介ページ（ダイヤモンド会員以外。起動時に表示し、✕ で通常の会員画面へ） */
export const FriendReferralPage = ({ onClose }: Props) => {
  const { sharing, notice, share } = useReferralShare(buildStandardReferralMessage);

  // 表示中はブラウザ本体の背景も白にし、画面下部の余白やバウンス時に別の色が見えないようにする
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

  return (
    // ページ自体は画面の高さに固定してスクロールさせず、内容が収まらない場合は main の内側だけをスクロールする
    // （以前の shareTargetPicker 方式で、ページがスクロールした状態だと iOS で送信先選択画面が上にずれたことへの対策。
    //   現在は LINE 共有 URL で送信しているが、ページ全体が動かない方が表示が安定するため維持している）
    // 上端はセーフエリア分の余白を確保し、✕ がステータスバー等に重ならないようにする
    <div className="h-[100dvh] overflow-hidden max-w-md mx-auto bg-white text-[#4a4a4a] font-sans flex flex-col pt-[env(safe-area-inset-top)]">
      {/* ✕ */}
      <header className="shrink-0 flex items-center justify-end px-5 h-12">
        <button
          type="button"
          onClick={onClose}
          aria-label="通常の会員画面へ"
          className="w-[4.5em] h-full flex items-center justify-end text-[#7a7a7a] hover:text-[#4a4a4a] active:text-[#a0a0a0] transition -mr-2 pr-2"
        >
          <X className="w-6 h-6" strokeWidth={1.25} />
        </button>
      </header>

      <main className="flex-1 min-h-0 overflow-y-auto overscroll-y-contain flex flex-col">
        {/* 内容が少ない時は残りの高さまで広がり（ボタンは mt-auto で下寄せ）、多い時は縮まずに main 内でスクロールする */}
        <div className="grow shrink-0 flex flex-col items-center px-6 pb-[calc(1.5rem+env(safe-area-inset-bottom))]">
          {/* タイトル */}
          <p className="text-[10px] tracking-[0.5em] pl-[0.5em] text-[#7a7a7a] uppercase mb-2">Friend Referral</p>
          <h1 className="text-[22px] font-bold tracking-[0.25em] pl-[0.25em] text-[#3a3a3a]">お友だち紹介</h1>

          {/* ギフトボックス（高さは画面サイズに連動） */}
          <div className="shrink-0 aspect-square my-4 h-[clamp(96px,16dvh,140px)]">
            <GiftIllustration />
          </div>

          <p className="text-[11px] leading-relaxed tracking-wider text-[#7a7a7a] text-center mb-3">
            GLEAM をお友だちにご紹介ください。<br />
            ご紹介いただいたお友だちと、紹介したあなたに
          </p>
          <p className="text-lg font-bold leading-snug tracking-[0.15em] text-[#3a3a3a] text-center mb-6">
            おふたりにそれぞれ<br />特典をプレゼント
          </p>

          {/* 3ステップ */}
          <ol className="w-full flex items-start justify-center gap-1 mb-2">
            {STEPS.map((label, i) => (
              <Fragment key={label}>
                {i > 0 && (
                  <li aria-hidden="true" className="pt-1.5 text-[#a0a0a0]">
                    <ChevronRight className="w-4 h-4" strokeWidth={1.25} />
                  </li>
                )}
                <li className="flex-1 flex flex-col items-center text-center">
                  <span className="w-7 h-7 rounded-full border border-[#5a5a5a] flex items-center justify-center text-[11px] font-mono text-[#5a5a5a] mb-1.5">
                    {i + 1}
                  </span>
                  <span className="text-[10px] leading-snug tracking-wider text-[#5a5a5a] whitespace-pre-line">{label}</span>
                </li>
              </Fragment>
            ))}
          </ol>

          <ChevronDown className="w-5 h-5 text-[#a0a0a0] my-2 shrink-0" strokeWidth={1.25} aria-hidden="true" />

          {/* 特典 */}
          <div className="w-full grid grid-cols-2 gap-3 mb-3">
            <div className="bg-[#f2f2f2] py-4 px-2 text-center">
              <p className="text-[11px] font-bold tracking-widest text-[#4a4a4a] mb-1">お友だち</p>
              <p className="text-[10px] tracking-wider text-[#7a7a7a] mb-2">その場で使える</p>
              <p className="leading-none text-[#3a3a3a]">
                <span className="text-2xl font-light font-mono">1,000</span>
                <span className="text-[11px] ml-0.5 tracking-wider">円分クーポン</span>
              </p>
            </div>
            <div className="bg-[#f2f2f2] py-4 px-2 text-center">
              <p className="text-[11px] font-bold tracking-widest text-[#4a4a4a] mb-1">紹介した方</p>
              <p className="text-[10px] tracking-wider text-[#7a7a7a] mb-2">お友だちのご利用後に</p>
              <p className="leading-none text-[#3a3a3a]">
                <span className="text-2xl font-light font-mono">1,000</span>
                <span className="text-[11px] ml-0.5 tracking-wider">ポイント</span>
              </p>
            </div>
          </div>
          <p className="w-full text-[9px] leading-relaxed tracking-wider text-[#a0a0a0] mb-5">
            ※ クーポンはお友だちが紹介リンクからマイページに登録すると届きます。<br />
            ※ ポイントはお友だちが当店をご利用（初回のお買い物）後に付与されます。<br />
            ※ 紹介リンクは1つにつき1名様まで有効です。
          </p>

          {notice && (
            <div className="w-full border border-[#d0d0d0] bg-[#f8f9fa] px-4 py-2 mb-3 text-center">
              <p className="text-[11px] tracking-wider text-[#4a4a4a]">{notice.text}</p>
              {notice.url && (
                <p className="mt-1 text-[10px] font-mono tracking-wider text-[#7a7a7a] break-all select-all">{notice.url}</p>
              )}
            </div>
          )}

          {/* 友だちに紹介する */}
          <button
            type="button"
            onClick={share}
            disabled={sharing}
            className="mt-auto w-full shrink-0 bg-[#1c1c1c] text-white py-4 flex items-center justify-center gap-3 text-base font-bold tracking-[0.2em] pl-[0.2em] hover:bg-[#333333] active:bg-[#444444] transition disabled:opacity-60"
          >
            {sharing ? 'リンクを作成中...' : '友だちに紹介する'}
            {!sharing && <ArrowRight className="w-5 h-5" strokeWidth={1.5} />}
          </button>
        </div>
      </main>
    </div>
  );
};
