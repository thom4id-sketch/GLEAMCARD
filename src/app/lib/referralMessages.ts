/** ダイヤモンド会員からの紹介で、ご紹介された方が受け取る特典（初回のお買い物 %OFF） */
export const DIAMOND_REFERRAL_DISCOUNT = 5;

/** ダイヤモンド会員からの紹介メッセージ（お友だちは初回のお買い物が5%OFF） */
export const buildDiamondReferralMessage = (url: string) =>
  `GLEAM 会員のご紹介です。\n` +
  `こちらのリンクから会員登録いただくと、初回のお買い物が${DIAMOND_REFERRAL_DISCOUNT}%OFFになるクーポンをプレゼントいたします。\n\n` +
  url;

/** 通常会員からの紹介メッセージ（お友だちに1,000円OFFクーポン） */
export const buildStandardReferralMessage = (url: string) =>
  `GLEAM 会員のご紹介です。\n` +
  `こちらのリンクから会員登録いただくと、1,000円OFFクーポンをプレゼントいたします。\n\n` +
  url;
