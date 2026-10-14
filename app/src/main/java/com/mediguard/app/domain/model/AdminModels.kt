package com.mediguard.app.domain.model

data class AdminDashboardStats(
    val totalUsers: Int = 0,
    val activeUsers: Int = 0,
    val suspendedUsers: Int = 0,
    val totalFeedback: Int = 0,
    val userGrowthPercent: String = "+12%",
    val activeRatePercent: String = "89% active",
    val suspendedPercent: String = "-3%",
    val feedbackGrowthPercent: String = "+24%"
)

data class ChartPoint(
    val label: String,
    val value: Float
)

data class FeedbackCategoryStat(
    val categoryName: String,
    val count: Int,
    val percentage: Int,
    val colorHex: String
)
