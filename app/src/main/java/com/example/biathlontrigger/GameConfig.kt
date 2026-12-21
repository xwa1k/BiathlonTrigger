package com.example.biathlontrigger

data class GameConfig(
    // Кнопки лыж (L / P) в долях экрана (ландшафт)
    val leftX: Float = 0.16f,
    val leftY: Float = 0.78f,
    val rightX: Float = 0.84f,
    val rightY: Float = 0.78f,
    val ringRadiusRatio: Float = 0.08f,
    val greenThreshold: Float = 45f,
    val skiCooldownMs: Long = 135L,

    // Полоса 5 мишеней на экране стрельбы
    val targetsLeftRatio: Float = 0.25f,
    val targetsRightRatio: Float = 0.75f,
    val targetsTopRatio: Float = 0.08f,
    val targetsBottomRatio: Float = 0.22f,

    // Стрельба и дыхание
    val shotHoldMs: Long = 120L,
    val shotCooldownMs: Long = 350L,
    val aimStartXRatio: Float = 0.50f,
    val aimStartYRatio: Float = 0.50f
)
