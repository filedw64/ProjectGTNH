package moze_intel.projecte.utils;

import org.lwjgl.input.Keyboard;

/**
 * Enumeration of ProjectE keybinds and their DEFAULT key code. Use ClientKeyHelper to get runtime key code from MC Keybind.
 * To add keybinds, simply add them here and handle them in KeyPressPKT. The rest should happen automagically(tm).
 */
public enum PEKeybind
{
	CHARGE("pe.key.charge", Keyboard.KEY_V),
	EXTRA_FUNCTION("pe.key.extra_function", Keyboard.KEY_C),
	FIRE_PROJECTILE("pe.key.fire_projectile", Keyboard.KEY_R),
	MODE("pe.key.mode", Keyboard.KEY_G),
	// 追加在末尾：KeyPressPKT 按 ordinal 在线上传，位置固定能让老存档/老客户端里的序号保持原义
	ARMOR_CONFIG("pe.key.armor_config", Keyboard.KEY_P);


	public final String keyName;
	public final int defaultKeyCode;

	PEKeybind(String keyName, int defaultKeyCode)
	{
		this.keyName = keyName;
		this.defaultKeyCode = defaultKeyCode;
	}
}
