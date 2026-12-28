# SPDX-License-Identifier: GPL-3.0-or-later
# To be sourced: starts a virtual phone with the api level in $api, and leaves $adb. Only for GitHub's machines.
image="system-images;android-$api;default;x86_64"
sdk="$ANDROID_HOME/cmdline-tools/latest/bin"
adb="$ANDROID_HOME/platform-tools/adb"
# Both tools must agree on where the virtual phone is, and by default they may not.
export ANDROID_AVD_HOME="$HOME/.android/avd"
mkdir -p build/phone "$ANDROID_AVD_HOME"

sudo chmod 666 /dev/kvm
yes | "$sdk/sdkmanager" --licenses > /dev/null || true
"$sdk/sdkmanager" emulator platform-tools "$image" > /dev/null
echo no | "$sdk/avdmanager" create avd --force --name phone --package "$image" --device pixel_6
# Without a size of its own the phone may give each app 16 MB, which no real phone does.
config="$ANDROID_AVD_HOME/phone.avd/config.ini"
sed -i '/^vm\.heapSize/d' "$config"
echo "vm.heapSize=256" >> "$config"
"$ANDROID_HOME/emulator/emulator" -avd phone -no-window -no-audio -no-boot-anim -no-snapshot \
  -gpu swiftshader_indirect > build/phone/emulator.log 2>&1 &
timeout 180 "$adb" wait-for-device || { cat build/phone/emulator.log >&2; exit 1; }
timeout 300 "$adb" shell 'while [ "$(getprop sys.boot_completed)" != 1 ]; do sleep 2; done'
for s in window_animation_scale transition_animation_scale animator_duration_scale; do
  "$adb" shell settings put global "$s" 0
done
echo "Emulator $("$ANDROID_HOME/emulator/emulator" -version 2>/dev/null | grep -om1 'version [0-9.]*' || true)," \
  "memory for each app: $("$adb" shell getprop dalvik.vm.heapsize), limit: $("$adb" shell getprop dalvik.vm.heapgrowthlimit)"
