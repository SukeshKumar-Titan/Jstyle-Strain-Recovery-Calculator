package com.fastrack.reflex.strainrecoverydemo

class DataEntity {
}

@androidx.annotation.Keep
data class JStyleSleepItem(
    val duration: Int,
    val sleepMode: CoreSleepMode,
)

enum class CoreSleepMode(val value: Int) {
    NONE(-1),
    AWAKE_SLEEP(0),
    VERY_SHALLOW_SLEEP(1), // Light Sleep
    SHALLOW_SLEEP(2), // Light Sleep
    REM_SLEEP(3),
    DEEP_SLEEP(4),
    NAP_SLEEP(5),
    UNDEFINED(-2),
    TIME_TO_FALL_SLEEP(6),
    ;

    companion object {
        fun reflex2Conversion(number: Int): CoreSleepMode {
            return when (number) {
                128 -> DEEP_SLEEP
                129 -> SHALLOW_SLEEP
                130 -> VERY_SHALLOW_SLEEP
                131 -> AWAKE_SLEEP
                else -> NONE
            }
        }

        fun reflex3Conversion(number: Int): CoreSleepMode {
            return when (number) {
                1 -> AWAKE_SLEEP
                2 -> SHALLOW_SLEEP
                3 -> DEEP_SLEEP
                else -> NONE
            }
        }

        fun reflexSlayConversion(number: Int): CoreSleepMode {
            return when (number) {
                250 -> DEEP_SLEEP
                251 -> VERY_SHALLOW_SLEEP
//                252 -> SHALLOW_SLEEP
                253 -> AWAKE_SLEEP
                else -> NONE
            }
        }

        fun reflexEasyTechConversion(number: Int): CoreSleepMode {
            return when (number) {
                0 -> DEEP_SLEEP
                1 -> SHALLOW_SLEEP
                2 -> AWAKE_SLEEP
                3 -> REM_SLEEP
                else -> NONE
            }
        }

        fun reflexDafitConversion(number: Int): CoreSleepMode {
            return when (number) {
                3 -> REM_SLEEP
                2 -> DEEP_SLEEP
                1 -> SHALLOW_SLEEP
                0 -> AWAKE_SLEEP
                else -> NONE
            }
        }

        fun titanACEConversion(number: Int): CoreSleepMode {
            return when (number) {
                4 -> REM_SLEEP
                3 -> DEEP_SLEEP
                2 -> SHALLOW_SLEEP
                1 -> AWAKE_SLEEP
                else -> NONE
            }
        }

        fun reflexLinwearConversion(number: Int): CoreSleepMode {
            return when (number) {
                4 -> NAP_SLEEP
                3 -> REM_SLEEP
                2 -> DEEP_SLEEP
                1 -> SHALLOW_SLEEP
                0 -> AWAKE_SLEEP
                else -> NONE
            }
        }

        fun titanLifePhillipsConversion(number: Byte): CoreSleepMode {
            return when (number) {
                4.toByte() -> AWAKE_SLEEP
                3.toByte() -> REM_SLEEP
                2.toByte() -> SHALLOW_SLEEP //light sleep
                1.toByte() -> DEEP_SLEEP
                else -> UNDEFINED
            }
        }

        fun reflexTopStepsConversion(number: Int): CoreSleepMode {
            return when (number) {
                4 -> REM_SLEEP
                3 -> AWAKE_SLEEP
                1 -> DEEP_SLEEP
                2 -> SHALLOW_SLEEP//Light Sleep
                else -> NONE
            }
        }

        fun titanLifeConversion(number: Int): CoreSleepMode {
            return when (number) {
                0 -> AWAKE_SLEEP
                -1 -> AWAKE_SLEEP
                2 -> REM_SLEEP
                3 -> SHALLOW_SLEEP //light sleep
                4 -> DEEP_SLEEP
                6 -> TIME_TO_FALL_SLEEP
                else -> UNDEFINED
            }
        }

        fun tgConversion(number: Int): CoreSleepMode {
            return when (number) {
                4 -> REM_SLEEP
                3 -> DEEP_SLEEP
                2 -> SHALLOW_SLEEP
                1 -> AWAKE_SLEEP
                else -> NONE
            }
        }

        fun jsConversion(number: Int): CoreSleepMode {
            return when (number) {
                1 -> DEEP_SLEEP
                2 -> SHALLOW_SLEEP
                3 -> REM_SLEEP
                else -> AWAKE_SLEEP
            }
        }

        /*
            0 -> Activity ---> As per vendor, This state won't come
            1 -> Enter and it's treated as Light Sleep --------> Sleep Start time
            2 -> Wake
            3 -> Rem
            4 -> Light
            5 -> Deep
            6 -> quit
            7 -> unknown -----> for future requirement
            8 -> summary -----> will not come
        */
        fun reflexEastApexConversion(number: Int): CoreSleepMode {
            return when (number) {
                0 -> NONE
                1 -> SHALLOW_SLEEP
                2 -> AWAKE_SLEEP
                3 -> REM_SLEEP
                4 -> SHALLOW_SLEEP
                5 -> DEEP_SLEEP
                6 -> NONE
                7 -> NONE
                8 -> NONE
                else -> NONE
            }
        }

        fun reflexInnovaTechConversion(number: Int): CoreSleepMode {
            return when (number) {
                1 -> AWAKE_SLEEP
                2 -> DEEP_SLEEP
                3 -> SHALLOW_SLEEP
                4 -> REM_SLEEP
                else -> NONE
            }
        }

        fun reflexHawofitConversion(number: Int): CoreSleepMode {
            return when (number) {
                0 -> DEEP_SLEEP
                1 -> SHALLOW_SLEEP
                2 -> AWAKE_SLEEP
                5 -> REM_SLEEP
                7 -> NAP_SLEEP
                else -> NONE
            }
        }

        fun reflexCreekConversion(number: Int): CoreSleepMode {
            return when (number) {
                1 -> AWAKE_SLEEP
                2 -> SHALLOW_SLEEP
                3 -> DEEP_SLEEP
                4 -> REM_SLEEP
                else -> NONE
            }
        }

        fun reflexSOPConversation(number: Int): CoreSleepMode {
            return when (number) {
                1 -> DEEP_SLEEP
                2 -> SHALLOW_SLEEP
                3 -> AWAKE_SLEEP
                4 -> REM_SLEEP
                5 -> NAP_SLEEP
                else -> NONE
            }
        }
    }
}
