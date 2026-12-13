package com.keiba.core;

/** 1レースの物理的条件(競馬場・距離・馬場・天候・シード)。 */
public final class RaceSpec {
    public CourseLayout course;
    public int distance = 2000;
    public Enums.Ground ground = Enums.Ground.GOOD;
    public Enums.Weather weather = Enums.Weather.SUNNY;
    public long seed = 1;
    /** プレイヤー馬の目標速度ボーナス(割合) */
    public double playerSpeedEdge = 0.0005;
    /** プレイヤー馬のスキル発動率ボーナス(絶対値) */
    public double playerSkillEdge = 0.015;

    /** 荒れやすさ(倍率)。レースごとに準備時の値を入れる。0以下なら設定の標準値 */
    public double chaos = 0;
    public double chaos() { return chaos > 0 ? chaos : TradeSettings.get("race.chaos"); }

    public Enums.Surface surface() { return course.surface; }
}
