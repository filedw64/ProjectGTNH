package moze_intel.projecte.integration.gt;

/**
 * 石化模块的三张表、十八条配方与五档时长系数：<b>纯数据，全仓库只有这一份</b>。
 *
 * <p><b>为什么材质写成字符串而不是 {@code Materials} 常量。</b>本仓库的 JUnit JVM 里没有 Forge 的流体注册表，让
 * {@code Materials}/{@code OrePrefixes} 做静态初始化会在跑到断言之前就失败（同一条约束写在
 * {@code PeHotIngotConversionTest:22-27} 里）。这里的字符串就是 {@code Materials.get(String)} 的键，也就是
 * {@code MaterialsInit1.java:468} 那一列构造参数里的 {@code aName}（{@code Materials.java:1143-1144} 把它放进
 * {@code MATERIALS_MAP}）：游戏内由 {@link PePetrochemical} 解析成真材质，测试直接比对字符串。键写错的表现是
 * 游戏内只打一行 warn、这张表少一条配方，而不是一个猜出来的材质。</p>
 *
 * <p><b>为什么是五档系数而不是十五个时长。</b>GT 原生四个油蒸馏配方是"每千升若干 tick"（
 * {@code DistilleryRecipes.java:502-552}：石油 64、原油 32、轻油 21、重油 100），本模块的三张表沿用同一口径，第五档
 * 极重油 150 = 重油 100 × 1.5（"1 kL 极重油按 1.5 kL 重油计"这条口径本身）。时长由
 * {@link PePetrochemical#durationTicks(long, int)} 从"升数 × 系数"算出来，所以十五个时长不是抄进去的数字，而是同一处
 * 算术的十五次取值。换算只有那一个方法，测试直接测它。</p>
 *
 * <p><b>极重油那一条的 1.5 通分成整数。</b>{@code 2 kL 极重油 ≡ 3 kL 重油}，于是那一行写成"体积 = 重油行 × 2、
 * 产物 = 重油行 × 3、系数 = 重油系数 × 1.5（150 tick / 润滑油 375 / 1125 / 6000）"，时长天然是重油行的 3 倍，
 * 表里没有分数，也不需要第二套取整规则。测试逐字段按这条性质比对两行。</p>
 *
 * <p><b>为什么润滑油也只有三个系数。</b>油料行额外产出一份润滑油，量 = 输入升数 × 每千升系数 ÷ 1000，由
 * {@link PePetrochemical#lubricantLitres(long, int)} 算出来（除不尽时向下取整）。十五条油料行的十五个数因此不是抄进去的
 * 常量，表里只有 250 / 750 / 4000 三个系数；{@link Recipe#fluidOutputCount()} 就是"声明条数 + 1"（木化行是 + 0，见下一段），
 * 测试按它断言流体条数为 6 / 15·16·16·16 / 16·16·16·16 与三条木化行的 17。</p>
 *
 * <p><b>第六条是木化行：输入是矿辞，不是流体。</b>每张表的第六行吃 {@code logWood}（任何原木，含模组原木）而不是油料：
 * 输入量按<b>原木个数</b>记（{@link Recipe#logs}），时长由 {@link PePetrochemical#woodDurationTicks(long)} 从 GT 原生
 * 木料配方的"16 个原木折 5 tick"算出来（暗物质 24 → 8、红物质 2000 → 625、泛银河 160000 → 50000 tick），产物是 1 个
 * 小堆木炭粉加 17 种流体。木化行<b>不产润滑油</b>：{@link Recipe#lubricantPerKilolitre} 是 0，
 * {@link Recipe#fluidOutputCount()} 因此报"17 + 0"而不是"16 + 1"，{@link PePetrochemical#pe$resolveFluids} 那一侧也
 * 在系数为 0 时直接早退、不会交出一条 0 mB 的流体。</p>
 *
 * <p><b>为什么物品也照抄形态名。</b>硫粉 = {@code dust} + {@code Sulfur}、小撮碳粉 = {@code dustTiny} +
 * {@code Carbon}、小堆木炭粉 = {@code dustSmall} + {@code Charcoal}，三个形态名是 {@code OrePrefixes} 的枚举名，
 * 解析同样在 {@link PePetrochemical} 一侧（只认这三个名字，见那里的 {@code pe$prefix}）。</p>
 *
 * <p><b>量级。</b>最大流体输出 178,432,000 mB（泛银河轻油的氢气）、最大润滑油 52,480,000 mB、最大物品 296,801 个，
 * 木化行最大的产物是泛银河的 7,200,000 mB 甲醇与 60,000 个小堆木炭粉，也都落在 {@code int} 内；中间量有两处（"升数 × 时长系数"最大 1.78432e8 × 100，"升数 × 润滑油系数"最大 1.312e7 × 4000 =
 * 5.248e10），{@code long} 装得下，见 {@link PePetrochemical#durationTicks(long, int)} 与
 * {@link PePetrochemical#lubricantLitres(long, int)}。</p>
 */
public final class PePetrochemicalTables {

    /** 石油的时长系数：原生每千升 64 tick（{@code DistilleryRecipes.java:502-552}）。 */
    public static final int OIL_TICKS_PER_KILOLITRE = 64;
    /** 原油：原生每千升 32 tick，同一条来源。 */
    public static final int OIL_MEDIUM_TICKS_PER_KILOLITRE = 32;
    /** 轻油：原生每千升 21 tick，同一条来源。 */
    public static final int OIL_LIGHT_TICKS_PER_KILOLITRE = 21;
    /** 重油：原生每千升 100 tick，同一条来源。 */
    public static final int OIL_HEAVY_TICKS_PER_KILOLITRE = 100;
    /**
     * 极重油：每千升 150 tick = 重油 100 的 1.5 倍，即"1 kL 极重油按 1.5 kL 重油计"这条口径本身。
     *
     * <p>它与 {@code litres} 一起把 1.5 通分掉：那一行的体积是重油行的 2 倍，产物是重油行的 3 倍，于是
     * {@code 2 kL 极重油 ≡ 3 kL 重油}，时长 {@code 2 × 150 = 300} 正好是重油行 {@code 2 × 100 = 200} 的 3 倍。</p>
     */
    public static final int OIL_EXTRA_HEAVY_TICKS_PER_KILOLITRE = 150;

    /** 暗物质表的润滑油系数：每千升输入油料 250 L。 */
    public static final int DARK_LUBRICANT_PER_KILOLITRE = 250;
    /** 红物质表：每千升 750 L。 */
    public static final int RED_LUBRICANT_PER_KILOLITRE = 750;
    /** 泛银河表：每千升 4000 L。 */
    public static final int GALACTIC_LUBRICANT_PER_KILOLITRE = 4_000;

    /** 极重油行的润滑油系数：同表系数 × 1.5（暗物质 250 → 375）。 */
    public static final int DARK_EXTRA_HEAVY_LUBRICANT_PER_KILOLITRE = 375;
    /** 红物质 750 → 1125。 */
    public static final int RED_EXTRA_HEAVY_LUBRICANT_PER_KILOLITRE = 1_125;
    /** 泛银河 4000 → 6000。 */
    public static final int GALACTIC_EXTRA_HEAVY_LUBRICANT_PER_KILOLITRE = 6_000;

    /**
     * 木化行的输入：矿辞 {@code logWood}，也就是"任何原木（含模组原木）"。
     *
     * <p>它不是材质键：{@code Materials.get("logWood")} 解析不到任何材质，所以木化行走的是<b>矿辞</b>这条路，见
     * {@link PePetrochemical#pe$addToMap} 里按条目展开的那一段。</p>
     */
    public static final String WOOD_ORE_DICT = "logWood";
    /** GT 原生木料换算的分母：16 个原木折 5 tick（{@link PePetrochemical#woodDurationTicks(long)} 的 5 / 16）。 */
    public static final int WOOD_LOGS_PER_UNIT = 16;
    /** … 折出来的 tick 数。 */
    public static final int WOOD_TICKS_PER_UNIT = 5;

    /** 一条流体产物：材质键 + 毫桶。 */
    public static final class Fluid {

        public final String material;
        public final int millibuckets;

        private Fluid(String material, int millibuckets) {
            this.material = material;
            this.millibuckets = millibuckets;
        }
    }

    /** 一条物品产物：形态键 + 材质键 + 个数。 */
    public static final class Item {

        public final String prefix;
        public final String material;
        public final int count;

        private Item(String prefix, String material, int count) {
            this.prefix = prefix;
            this.material = material;
            this.count = count;
        }
    }

    /**
     * 一条配方：输入流体与升数、时长系数、润滑油系数、全部流体产物、全部物品产物。
     *
     * <p>润滑油<b>不在</b> {@link #fluids} 里：它的量不是常量，而是"输入升数 × {@link #lubricantPerKilolitre} ÷
     * 1000"由 {@link PePetrochemical#lubricantLitres(long, int)} 算出来的。把十五条的十五个数抄进表里就多出一份迟早
     * 与口径对不上的副本，所以这里只留三个系数。</p>
     */
    public static final class Recipe {

        /** 油料行的输入材质键；木化行是 {@code null}（它吃的是矿辞，见 {@link #oreDictInput}）。 */
        public final String input;
        public final int litres;
        public final int ticksPerKilolitre;
        /** 每千升输入油料折出的润滑油量：暗物质 250、红物质 750、泛银河 4000；木化行是 0（不产润滑油）。 */
        public final int lubricantPerKilolitre;
        /** 木化行的矿辞输入名（{@link #WOOD_ORE_DICT}）；油料行是 {@code null}。 */
        public final String oreDictInput;
        /** 木化行吃掉的原木个数；油料行是 0。 */
        public final int logs;
        public final Fluid[] fluids;
        public final Item[] items;

        private Recipe(String input, int litres, int ticksPerKilolitre, int lubricantPerKilolitre,
            String oreDictInput, int logs, Fluid[] fluids, Item[] items) {
            this.input = input;
            this.litres = litres;
            this.ticksPerKilolitre = ticksPerKilolitre;
            this.lubricantPerKilolitre = lubricantPerKilolitre;
            this.oreDictInput = oreDictInput;
            this.logs = logs;
            this.fluids = fluids;
            this.items = items;
        }

        /** 这一行是不是木化行：矿辞输入 + 物品产物，不产润滑油。 */
        public boolean isWood() {
            return oreDictInput != null;
        }

        /** 一行的输入量：油料行是升数，木化行是原木个数（测试与诊断行都读这一处）。 */
        public int inputAmount() {
            return oreDictInput == null ? litres : logs;
        }

        /** 一行的名字：油料行是材质键，木化行是 {@code logWood x24}（日志与诊断行用它，{@link #input} 对它是 null）。 */
        public String label() {
            return oreDictInput == null ? input : oreDictInput + " x" + logs;
        }

        /**
         * 这条配方的<b>真实</b>流体产物条数：{@link #fluids} 里声明的那些，再加一条由 {@link #lubricantPerKilolitre}
         * 折出来的润滑油副产物——<b>系数为 0 时没有那一条</b>（木化行：17 条声明、0 条润滑油、报 17）。
         *
         * <p>它不等于 {@code fluids.length}，也不该由 {@code fluids} 里多写一行来表达——润滑油是一份按比例算出来的产物，
         * 不是一份写死的产物。{@code PePetrochemical.pe$resolveFluids} 交出的表就是这么多条，NEI 的槽位数也按它算。</p>
         */
        public int fluidOutputCount() {
            return fluids.length + (lubricantPerKilolitre > 0 ? 1 : 0);
        }
    }

    /** 三张表的角色，按"暗物质、红物质、泛银河"的次序；注册与测试都走这一份。 */
    private static final HatchRole[] PE_ROLES = new HatchRole[] { HatchRole.PETROCHEM_DARK_MATTER,
        HatchRole.PETROCHEM_RED_MATTER, HatchRole.PETROCHEM_PAN_GALACTIC };

    /**
     * 暗物质表：六条——五条油料（石油 / 原油 / 轻油 / 重油 / 极重油），每条 5 流体 + 润滑油 = 6 流体，外加 1 物品
     * （硫粉）；第六条是木化行（24 个原木 → 17 流体 + 小堆木炭粉，无润滑油）。物品从不带环烷酸之外的第二形态，油料行的
     * 第五个流体是环烷酸（{@code MaterialsKevlar.NaphthenicAcid}，{@code MaterialsKevlar.java:468}）。
     */
    private static final Recipe[] PE_DARK = new Recipe[] {
        recipe("Oil", 48_000, OIL_TICKS_PER_KILOLITRE, DARK_LUBRICANT_PER_KILOLITRE,
            fluids("LightFuel", 48_000, "Naphtha", 19_200, "HeavyFuel", 14_400, "Gas", 57_600, "NaphthenicAcid", 720),
            items(item("dust", "Sulfur", 11))),
        recipe("OilMedium", 60_000, OIL_MEDIUM_TICKS_PER_KILOLITRE, DARK_LUBRICANT_PER_KILOLITRE,
            fluids("LightFuel", 30_000, "Naphtha", 90_000, "HeavyFuel", 6_000, "Gas", 36_000, "NaphthenicAcid", 750),
            items(item("dust", "Sulfur", 13))),
        recipe("OilLight", 800_000, OIL_LIGHT_TICKS_PER_KILOLITRE, DARK_LUBRICANT_PER_KILOLITRE,
            fluids("LightFuel", 104_000, "Naphtha", 160_000, "HeavyFuel", 56_000, "Gas", 1_280_000, "NaphthenicAcid",
                12_000),
            items(item("dust", "Sulfur", 109))),
        recipe("OilHeavy", 80_000, OIL_HEAVY_TICKS_PER_KILOLITRE, DARK_LUBRICANT_PER_KILOLITRE,
            fluids("LightFuel", 36_000, "Naphtha", 12_000, "HeavyFuel", 80_000, "Gas", 48_000, "NaphthenicAcid", 4_000),
            items(item("dust", "Sulfur", 17))),
        recipe("OilExtraHeavy", 160_000, OIL_EXTRA_HEAVY_TICKS_PER_KILOLITRE, DARK_EXTRA_HEAVY_LUBRICANT_PER_KILOLITRE,
            fluids("LightFuel", 108_000, "Naphtha", 36_000, "HeavyFuel", 240_000, "Gas", 144_000, "NaphthenicAcid",
                12_000),
            items(item("dust", "Sulfur", 51))),
        // 第六条：木化。24 个原木 → 8 tick（ceil(24 × 5 ÷ 16)），17 种流体 + 6 个小堆木炭粉，不产润滑油。
        wood(24,
            fluids("AceticAcid", 240, "MethylAcetate", 24, "Methanol", 720, "Ethanol", 24, "Acetone", 120,
                "CarbonDioxide", 585, "CarbonMonoxide", 360, "Methane", 195, "Hydrogen", 180, "Ethylene", 180,
                "Benzene", 600, "Toluene", 150, "Phenol", 150, "Dimethylbenzene", 275, "1,3Dimethylbenzene", 275,
                "1,4Dimethylbenzene", 275, "Creosote", 375),
            items(item("dustSmall", "Charcoal", 6))) };

    /**
     * 红物质表：六条——五条油料（第 1 条 14 流体（没有环烷酸）+ 润滑油 = 15，其余 15 + 润滑油 = 16；每条 2 物品：小撮
     * 碳粉、硫粉），第六条是木化行（2000 个原木 → 17 流体 + 600 个小堆木炭粉，无润滑油）。
     */
    private static final Recipe[] PE_RED = new Recipe[] {
        recipe("Oil", 323_000, OIL_TICKS_PER_KILOLITRE, RED_LUBRICANT_PER_KILOLITRE,
            fluids("Toluene", 21_231, "Benzene", 77_623, "Phenol", 5_107, "Butene", 26_019, "Butadiene", 27_317,
                "Octane", 10_454, "Butane", 94_311, "Propane", 179_923, "Propene", 87_665, "Ethane", 251_312,
                "Ethylene", 121_533, "Methane", 689_700, "Hydrogen", 549_245, "Helium", 43_293),
            items(item("dustTiny", "Carbon", 828), item("dust", "Sulfur", 74))),
        recipe("OilMedium", 646_000, OIL_MEDIUM_TICKS_PER_KILOLITRE, RED_LUBRICANT_PER_KILOLITRE,
            fluids("Toluene", 34_148, "Benzene", 133_919, "Phenol", 4_734, "Butene", 55_128, "Butadiene", 71_133,
                "Octane", 11_598, "Butane", 256_762, "Propane", 415_022, "Propene", 219_533, "Ethane", 592_329,
                "Ethylene", 273_613, "Methane", 1_118_196, "Hydrogen", 549_245, "Helium", 43_293, "NaphthenicAcid",
                16_154),
            items(item("dustTiny", "Carbon", 1_567), item("dust", "Sulfur", 140))),
        recipe("OilLight", 1_292_000, OIL_LIGHT_TICKS_PER_KILOLITRE, RED_LUBRICANT_PER_KILOLITRE,
            fluids("Toluene", 18_200, "Benzene", 63_168, "Phenol", 4_587, "Butene", 22_074, "Butadiene", 25_841,
                "Octane", 6_067, "Butane", 93_879, "Propane", 157_701, "Propene", 101_837, "Ethane", 242_178,
                "Ethylene", 289_540, "Methane", 2_338_192, "Hydrogen", 2_929_304, "Helium", 230_898, "NaphthenicAcid",
                19_385),
            items(item("dustTiny", "Carbon", 1_588), item("dust", "Sulfur", 176))),
        recipe("OilHeavy", 1_292_000, OIL_HEAVY_TICKS_PER_KILOLITRE, RED_LUBRICANT_PER_KILOLITRE,
            fluids("Toluene", 136_952, "Benzene", 372_228, "Phenol", 56_677, "Butene", 90_594, "Butadiene", 86_215,
                "Octane", 27_487, "Butane", 347_043, "Propane", 562_826, "Propene", 257_479, "Ethane", 721_852,
                "Ethylene", 339_587, "Methane", 1_672_237, "Hydrogen", 1_098_489, "Helium", 86_587, "NaphthenicAcid",
                64_617),
            items(item("dustTiny", "Carbon", 2_815), item("dust", "Sulfur", 274))),
        recipe("OilExtraHeavy", 2_584_000, OIL_EXTRA_HEAVY_TICKS_PER_KILOLITRE, RED_EXTRA_HEAVY_LUBRICANT_PER_KILOLITRE,
            fluids("Toluene", 410_856, "Benzene", 1_116_684, "Phenol", 170_031, "Butene", 271_782, "Butadiene",
                258_645, "Octane", 82_461, "Butane", 1_041_129, "Propane", 1_688_478, "Propene", 772_437, "Ethane",
                2_165_556, "Ethylene", 1_018_761, "Methane", 5_016_711, "Hydrogen", 3_295_467, "Helium", 259_761,
                "NaphthenicAcid", 193_851),
            items(item("dustTiny", "Carbon", 8_445), item("dust", "Sulfur", 822))),
        // 第六条：木化。2000 个原木 → 625 tick（ceil(2000 × 5 ÷ 16)），产物 = 暗物质木化行 ×100。
        wood(2_000,
            fluids("AceticAcid", 24_000, "MethylAcetate", 2_400, "Methanol", 72_000, "Ethanol", 2_400, "Acetone",
                12_000, "CarbonDioxide", 58_500, "CarbonMonoxide", 36_000, "Methane", 19_500, "Hydrogen", 18_000,
                "Ethylene", 18_000, "Benzene", 60_000, "Toluene", 15_000, "Phenol", 15_000, "Dimethylbenzene", 27_500,
                "1,3Dimethylbenzene", 27_500, "1,4Dimethylbenzene", 27_500, "Creosote", 37_500),
            items(item("dustSmall", "Charcoal", 600))) };

    /**
     * 泛银河表：六条——五条油料（每条 15 流体（含环烷酸）+ 润滑油 = 16 流体 + 2 物品；这一张的体积是红物质那一张的十倍
     * 量级），第六条是木化行（160000 个原木 → 17 流体 + 60000 个小堆木炭粉，无润滑油）。
     */
    private static final Recipe[] PE_GALACTIC = new Recipe[] {
        recipe("Oil", 1_640_000, OIL_TICKS_PER_KILOLITRE, GALACTIC_LUBRICANT_PER_KILOLITRE,
            fluids("Toluene", 1_026_370, "Benzene", 3_637_850, "Phenol", 219_500, "Butene", 1_240_870, "Butadiene",
                1_378_685, "Octane", 416_330, "Butane", 4_820_925, "Propane", 8_718_544, "Propene", 4_305_000, "Ethane",
                12_139_001, "Ethylene", 5_487_400, "Methane", 26_601_825, "Hydrogen", 16_728_000, "Helium", 1_318_560,
                "NaphthenicAcid", 24_600),
            items(item("dustTiny", "Carbon", 36_649), item("dust", "Sulfur", 376))),
        recipe("OilMedium", 6_560_000, OIL_MEDIUM_TICKS_PER_KILOLITRE, GALACTIC_LUBRICANT_PER_KILOLITRE,
            fluids("Toluene", 3_172_950, "Benzene", 11_816_750, "Phenol", 502_500, "Butene", 4_612_850, "Butadiene",
                5_816_975, "Octane", 1_019_150, "Butane", 20_929_375, "Propane", 34_231_680, "Propene", 17_815_320,
                "Ethane", 48_419_715, "Ethylene", 21_456_600, "Methane", 83_470_875, "Hydrogen", 33_456_000, "Helium",
                2_637_120, "NaphthenicAcid", 164_000),
            items(item("dustTiny", "Carbon", 127_283), item("dust", "Sulfur", 1_421))),
        recipe("OilLight", 13_120_000, OIL_LIGHT_TICKS_PER_KILOLITRE, GALACTIC_LUBRICANT_PER_KILOLITRE,
            fluids("Toluene", 1_706_950, "Benzene", 5_853_150, "Phenol", 378_500, "Butene", 2_035_010, "Butadiene",
                2_393_895, "Octane", 539_070, "Butane", 8_605_175, "Propane", 14_540_032, "Propene", 8_657_560, "Ethane",
                21_557_883, "Ethylene", 20_287_000, "Methane", 150_899_475, "Hydrogen", 178_432_000, "Helium",
                14_064_640, "NaphthenicAcid", 196_800),
            items(item("dustTiny", "Carbon", 114_251), item("dust", "Sulfur", 1_788))),
        recipe("OilHeavy", 13_120_000, OIL_HEAVY_TICKS_PER_KILOLITRE, GALACTIC_LUBRICANT_PER_KILOLITRE,
            fluids("Toluene", 12_694_610, "Benzene", 37_273_050, "Phenol", 3_983_500, "Butene", 10_472_710, "Butadiene",
                11_023_605, "Octane", 2_988_090, "Butane", 40_879_525, "Propane", 69_428_032, "Propene", 32_978_760,
                "Ethane", 92_323_313, "Ethylene", 39_197_000, "Methane", 161_959_225, "Hydrogen", 66_912_000, "Helium",
                5_274_240, "NaphthenicAcid", 656_000),
            items(item("dustTiny", "Carbon", 296_801), item("dust", "Sulfur", 2_788))),
        recipe("OilExtraHeavy", 26_240_000, OIL_EXTRA_HEAVY_TICKS_PER_KILOLITRE,
            GALACTIC_EXTRA_HEAVY_LUBRICANT_PER_KILOLITRE,
            fluids("Toluene", 38_083_830, "Benzene", 111_819_150, "Phenol", 11_950_500, "Butene", 31_418_130,
                "Butadiene", 33_070_815, "Octane", 8_964_270, "Butane", 122_638_575, "Propane", 208_284_096, "Propene",
                98_936_280, "Ethane", 276_969_939, "Ethylene", 117_591_000, "Methane", 485_877_675, "Hydrogen",
                200_736_000, "Helium", 15_822_720, "NaphthenicAcid", 1_968_000),
            items(item("dustTiny", "Carbon", 890_403), item("dust", "Sulfur", 8_364))),
        // 第六条：木化。160000 个原木 → 50000 tick（ceil(160000 × 5 ÷ 16)），产物 = 暗物质木化行 ×10000。
        wood(160_000,
            fluids("AceticAcid", 2_400_000, "MethylAcetate", 240_000, "Methanol", 7_200_000, "Ethanol", 240_000,
                "Acetone", 1_200_000, "CarbonDioxide", 5_850_000, "CarbonMonoxide", 3_600_000, "Methane", 1_950_000,
                "Hydrogen", 1_800_000, "Ethylene", 1_800_000, "Benzene", 6_000_000, "Toluene", 1_500_000, "Phenol",
                1_500_000, "Dimethylbenzene", 2_750_000, "1,3Dimethylbenzene", 2_750_000, "1,4Dimethylbenzene",
                2_750_000, "Creosote", 3_750_000),
            items(item("dustSmall", "Charcoal", 60_000))) };

    private PePetrochemicalTables() {}

    /** 三张表的角色，按表本身的次序（暗物质、红物质、泛银河）。 */
    public static HatchRole[] roles() {
        return PE_ROLES.clone();
    }

    /** 角色对应的表，或 {@code null}（这个角色不归石化模块）。每张表恰好六条，测试逐条比对。 */
    public static Recipe[] forRole(HatchRole role) {
        if (role == HatchRole.PETROCHEM_DARK_MATTER) return PE_DARK.clone();
        if (role == HatchRole.PETROCHEM_RED_MATTER) return PE_RED.clone();
        if (role == HatchRole.PETROCHEM_PAN_GALACTIC) return PE_GALACTIC.clone();
        return null;
    }

    private static Recipe recipe(String input, int litres, int ticksPerKilolitre, int lubricantPerKilolitre,
        Fluid[] fluids, Item[] items) {
        return new Recipe(input, litres, ticksPerKilolitre, lubricantPerKilolitre, null, 0, fluids, items);
    }

    /** 木化行：矿辞 {@link #WOOD_ORE_DICT} 输入 + 原木个数，没有流体系数、也不产润滑油（三个系数都是 0）。 */
    private static Recipe wood(int logs, Fluid[] fluids, Item[] items) {
        return new Recipe(null, 0, 0, 0, WOOD_ORE_DICT, logs, fluids, items);
    }

    /** {@code name, amount, name, amount, ...} 的成对写法：十二行配方因此是一行数据而不是一个构造器序列。 */
    private static Fluid[] fluids(Object... nameAmountPairs) {
        final Fluid[] out = new Fluid[nameAmountPairs.length / 2];
        for (int i = 0; i < out.length; i++) {
            out[i] = new Fluid((String) nameAmountPairs[i * 2], (Integer) nameAmountPairs[i * 2 + 1]);
        }
        return out;
    }

    private static Item[] items(Item... items) {
        return items;
    }

    private static Item item(String prefix, String material, int count) {
        return new Item(prefix, material, count);
    }
}
