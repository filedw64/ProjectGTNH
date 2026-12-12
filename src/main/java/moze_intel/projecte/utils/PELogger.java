package moze_intel.projecte.utils;

import moze_intel.projecte.PECore;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

public final class PELogger
{
	private static final Logger logger = LogManager.getLogger(PECore.MODID);
    /**
     * 诊断总闸。前缀为 {@code [PE} 的行（{@code [PEOut]}、{@code [PEHatch]}、{@code [PEDiv]}、{@code [PEStocking]}、
     * {@code [PEPattern]}、{@code [PE-SETTLE]}、{@code [PEDiag]} …）是排查问题时加的，默认**全关**：它们的共同点
     * 是每 tick 或每次结算都可能触发，一次实测十分钟里自有诊断行接近千行，把真正的决定埋掉了。
     *
     * <p>由 {@code GTHatchConfig} 在读配置后统一打开/关闭：只要 {@code debug}/{@code outputDebug}/
     * {@code patternDebug}/{@code diagForensic}/{@code diagnostics} 中任何一个为真，闸就打开。因此关日志不需要
     * 逐处改代码，也不需要重新编译——改配置重启即可。</p>
     */
    private static volatile boolean diagnostics;

    /** 诊断总闸的开关；{@code GTHatchConfig} 是唯一的调用者。 */
    public static void setDiagnostics(boolean on) {
        diagnostics = on;
    }

    /** 是否要丢掉这一行：只吞 {@code [PE} 开头的诊断，错误/警告与普通信息一律照旧。 */
    private static boolean pe$suppressed(String msg) {
        return !diagnostics && msg != null && msg.length() > 3 && msg.charAt(0) == '[' && msg.startsWith("[PE");
    }

    public static Logger getLogger() {
        return logger;
    }

    public static void logTrace(String msg)
    {
        logger.trace(msg);
    }

    public static void logDebug(String msg)
    {
        logger.debug(msg);
    }

	public static void logInfo(String msg)
	{
		if (pe$suppressed(msg)) return;
		logger.info(msg);
	}

    public static void logWarn(String msg)
    {
        logger.warn(msg);
    }

    public static void logError(String msg)
    {
        logger.error(msg);
    }

	public static void logFatal(String msg)
	{
		logger.fatal(msg);
	}

    public static void logTrace(String msg, Object... args)
    {
        logger.trace(String.format(msg, args));
    }

    public static void logDebug(String msg, Object... args)
    {
        logger.debug(String.format(msg, args));
    }

	public static void logInfo(String msg, Object... args)
	{
		logger.info(String.format(msg, args));
	}

    public static void logWarn(String msg, Object... args)
    {
        logger.warn(String.format(msg, args));
    }

    public static void logError(String msg, Object... args)
    {
        logger.error(String.format(msg, args));
    }

    public static void logFatal(String msg, Object... args)
    {
        logger.fatal(String.format(msg, args));
    }
}
