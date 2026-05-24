from pathlib import Path
path = Path(r"D:\Misc\alwayson-desk\src\alwayson\desk\Diagnostics.java")
text = path.read_text(encoding='utf-8')
replacements = {
    'parseFirstMatch(output, "condition:\\s*(\\w+)", 1)': 'parseFirstMatch(output, "condition:\\\\s*(\\\\w+)", 1)',
    'parseFirstMatch(profile, "Condition:\\s*(.*)")': 'parseFirstMatch(profile, "Condition:\\\\s*(.*)")',
    'parseFirstInt(executeCommand("system_profiler", "SPPowerDataType"), "Cycle Count:\\s*(\\d+)")': 'parseFirstInt(executeCommand("system_profiler", "SPPowerDataType"), "Cycle Count:\\\\s*(\\\\d+)")'
}
for old, new in replacements.items():
    if old not in text:
        print('MISSING:', old)
    text = text.replace(old, new)
path.write_text(text, encoding='utf-8')
print('done')
