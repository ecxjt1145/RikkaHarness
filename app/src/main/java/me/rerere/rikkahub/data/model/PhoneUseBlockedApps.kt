package me.rerere.rikkahub.data.model

/** Phone Use 默认禁止操作的包名；用户可在 Phone Use 设置里追加或移除。 */
val DEFAULT_PHONE_USE_BLOCKED_APPS: Set<String> = setOf(
    "com.eg.android.AlipayGphone", // 支付宝
    "com.unionpay", // 云闪付
    "com.tencent.mm", // 微信
    "com.paypal.android.p2pmobile", // PayPal
    "com.google.android.apps.walletnfcrel", // Google Wallet
    "com.google.android.apps.nbu.paisa.user", // Google Pay
    "com.icbc", // 工商银行
    "com.chinamworld.main", // 建设银行
    "com.android.bankabc", // 农业银行
    "com.chinamworld.bocmbci", // 中国银行
    "com.bankcomm.Bankcomm", // 交通银行
    "cmb.pb", // 招商银行
    "com.yitong.mbank.psbc", // 邮储银行
)
