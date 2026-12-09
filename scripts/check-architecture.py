#!/usr/bin/env python3
"""Keep configuration, persistence and layout independent of the live Android window host."""
from pathlib import Path
import re
import sys

root = Path(__file__).resolve().parents[1] / 'app/src/main/java/cn/paperfly/workbench'
errors = []
android_storage = {
    'android.content.Context', 'android.content.SharedPreferences', 'android.util.AtomicFile',
    'android.os.Handler', 'android.os.Looper',
}
for path in sorted(root.rglob('*.java')):
    rel = path.relative_to(root)
    imports = re.findall(r'^import\s+([\w.]+);', path.read_text(), re.MULTILINE)
    for dependency in imports:
        if dependency.startswith('rikka.shizuku.') and rel.parts[0] != 'activation':
            errors.append(f'{rel}: Shizuku SDK is only allowed in activation/')
        if rel.parts[0] == 'model':
            allowed = dependency.startswith(('java.', 'cn.paperfly.workbench.model.'))
        elif rel.parts[0] == 'data':
            allowed = dependency.startswith(('java.', 'org.json.', 'cn.paperfly.workbench.model.',
                                              'cn.paperfly.workbench.data.')) or dependency in android_storage
        elif path.name in {'StageLayout.java', 'StagePresentation.java', 'StageReenterPolicy.java', 'StageRefreshRatePolicy.java', 'StandaloneWatchPolicy.java', 'RailLazyLoadPolicy.java', 'FreeformGestureExclusion.java', 'CardSession.java', 'PaneLayout.java', 'WindowLoadQueue.java', 'WindowCanvasPolicy.java', 'ImeCanvasCompat.java', 'TaskHandoff.java', 'TaskTerminationPolicy.java', 'TaskRestore.java', 'EntryRoute.java', 'AdbEndpointIdentity.java', 'AdbEndpointCatalog.java', 'AdbPrerequisites.java', 'RootActivationPolicy.java', 'DockModel.java', 'MultitouchGesture.java', 'BridgeSource.java', 'ShizukuAccess.java', 'InputFocusGate.java', 'LiveKeyCoordinator.java', 'LiveLaunchPolicy.java', 'AppLockPolicy.java', 'CrossAppLaunchPolicy.java', 'AppCapabilitySignals.java', 'AppCapabilityProfiler.java', 'ViewportPlanner.java', 'AppSearchIndex.java', 'RotationHysteresisPolicy.java', 'AppOrientationPolicy.java', 'LiveTouchQueue.java', 'LiveTouchTracker.java', 'ActivityProbePolicy.java', 'PowerMonitorPolicy.java', 'StageReclaimPolicy.java', 'QuickSettingsTilePolicy.java', 'LiveCanvasPolicy.java'}:
            allowed = dependency.startswith(('java.', 'cn.paperfly.workbench.model.'))
        else:
            continue
        if not allowed:
            errors.append(f'{rel}: invalid layer dependency {dependency}')

for name in ['MainActivity.java', 'StageActivity.java']:
    text = (root / name).read_text()
    if re.search(r'\.(?:get|put)String\("components"', text):
        errors.append(f'{name}: legacy component storage bypasses WorkspaceRepository')

main_text = (root / 'MainActivity.java').read_text()
on_start = re.search(r'protected void onStart\(\)\{.*?\n    \}', main_text, re.DOTALL)
if on_start is not None and 'StageActivity.closeForLaunch()' in on_start.group(0):
    errors.append('MainActivity.java: onStart must not close a retained Stage session')
stage_text = (root / 'StageActivity.java').read_text()
if re.search(r'onTrimMemory\(int level\)\{[^}]*TRIM_MEMORY_BACKGROUND', stage_text):
    errors.append('StageActivity.java: ordinary background trim must not end the retained session')

manifest = (root.parents[3] / 'AndroidManifest.xml').read_text()
main_activity = re.search(r'<activity\s+android:name="\.MainActivity"(.*?)</activity>', manifest, re.DOTALL)
if main_activity is None or 'android.intent.category.LAUNCHER' not in main_activity.group(1):
    errors.append('AndroidManifest.xml: MainActivity must be the direct desktop entry')
if 'android:name=".LauncherActivity"' in manifest:
    errors.append('AndroidManifest.xml: remove the noHistory launcher trampoline')
stage_activity = re.search(r'<activity\s+android:name="\.StageActivity"[^>]*', manifest)
if stage_activity is None or 'android:launchMode="singleTask"' not in stage_activity.group(0) or 'android:taskAffinity=".stage"' not in stage_activity.group(0):
    errors.append('AndroidManifest.xml: StageActivity must stay in its own singleTask affinity for warm recovery')

if errors:
    print('\n'.join(errors), file=sys.stderr)
    sys.exit(1)
print('Architecture boundaries passed: model, storage, layout and legacy persistence access.')
