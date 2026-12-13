# Upload from Termux and build on GitHub

Put BOTH capri-port-1.zip and capri-port-2.zip in your phone's Download folder, then run these in Termux one line at a time.

    termux-setup-storage
    pkg update -y && pkg install -y git gh unzip
    cd ~ && unzip -o /sdcard/Download/capri-port-1.zip && unzip -o /sdcard/Download/capri-port-2.zip && cd capri-port
    gh auth login -h github.com -p https -w -s workflow
    gh auth setup-git
    git config --global user.name "YOUR NAME"
    git config --global user.email "YOUR GITHUB EMAIL"
    git init -b main && git add -A && git commit -m "Capri Android port"
    gh repo create capri-port --private --source=. --push

Then on github.com: your capri-port repo > Actions > Android > wait for the green check >
open the run > Artifacts > Capri-android. Unzip it and install app-debug.apk.

If the build is red, open the failed step, copy the red error lines and send them back.
