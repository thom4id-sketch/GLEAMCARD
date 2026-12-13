import { useEffect, useState } from 'react';
import { RouterProvider } from 'react-router';
import { router } from './routes';
import { AuthProvider, useAuth } from './context/AuthContext';
import { StoreProvider, useStore } from './context/StoreContext';
import { RegisterPage } from './pages/auth/RegisterPage';
import { DiamondMemberPage } from './pages/user/DiamondMemberPage';
import { FriendReferralPage } from './pages/user/FriendReferralPage';
import { LoadingScreen } from './components/LoadingScreen';

/** 投稿データ読み込み完了までローディングを継続するゲート */
const DataGate = () => {
  const { postsLoaded } = useStore();
  if (!postsLoaded) return <LoadingScreen />;
  return <RouterProvider router={router} />;
};

/** 認証状態に応じてコンテンツを切り替えるゲート */
const AuthGate = () => {
  const { status, error, currentUser, isAdmin } = useAuth();
  const isMember = !isAdmin && currentUser != null;
  const isDiamondUser = isMember && currentUser?.rank === 'DIAMOND';

  // 会員（管理者以外）は起動直後に紹介ページを表示し、「✕」で通常の会員画面へ切り替えられる
  // ダイヤモンド会員は専用ページ、それ以外はお友だち紹介ページ
  const [showLaunchPage, setShowLaunchPage] = useState(false);
  useEffect(() => {
    if (status === 'ready' && isMember) setShowLaunchPage(true);
  }, [status, isMember]);

  if (status === 'loading') {
    return <LoadingScreen />;
  }

  if (status === 'error') {
    return (
      <div className="min-h-screen max-w-md mx-auto flex items-center justify-center bg-[#f8f9fa] p-6">
        <div className="bg-white border border-[#d0d0d0] p-8 text-center shadow-sm">
          <p className="text-xs font-bold text-[#5a5a5a] tracking-widest mb-3">認証エラー</p>
          <p className="text-[11px] text-[#a0a0a0] tracking-wide">{error}</p>
        </div>
      </div>
    );
  }

  if (status === 'registering') {
    return <RegisterPage />;
  }

  // status === 'ready'
  if (isMember && showLaunchPage) {
    const close = () => setShowLaunchPage(false);
    return isDiamondUser
      ? <DiamondMemberPage onClose={close} />
      : <FriendReferralPage onClose={close} />;
  }

  return (
    <StoreProvider>
      <DataGate />
    </StoreProvider>
  );
};

function App() {
  return (
    <AuthProvider>
      <AuthGate />
    </AuthProvider>
  );
}

export default App;
