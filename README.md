<p align="center">
<a href="#" target="_blank"><img src="https://github.com/Xtr126/XtMapper/assets/80520774/2093a10b-f63f-4687-a4c9-d803f66d4e82" width="300px" height="300px"/></a>
</p>

<h1 align="center">
  XtMapper
</h1>
<p align="center">
  XtMapper, a free and open source keymapper. <br>
  Play your Android games with keyboard and mouse<br>
</p>

<p align="center">
  <a href="https://github.com/Xtr126/XtMapper/releases">
     <img src="https://img.shields.io/github/downloads/Xtr126/XtMapper/total.svg?style=for-the-badge&logo=android" height="30px"/>
  </a>
 </p>

## About and features
https://xtr126.github.io/XtMapper-docs/guides/about  
[Watch video on YouTube](https://www.youtube.com/watch?v=Slcu43xBV3M)  

 ## Screenshots

<details>

<summary>Click to expand</summary>

|   |   |   |
| ------------- | ------------- | ------------- |
|  <img src="https://raw.githubusercontent.com/Xtr126/XtMapper/refs/heads/dev/fastlane/metadata/android/en-US/images/phoneScreenshots/1.png"/>  |  <img src="https://github.com/user-attachments/assets/d5866a7b-241f-4ab6-9f1f-79538fe116d3"/>  |  <img src="https://github.com/user-attachments/assets/b7bd4346-c22e-485e-85b0-b05659afe183"/>  |
|  <img src="https://github.com/user-attachments/assets/9f8cabe9-9fea-4bf8-b215-d843bb6f15d6"/>  |  <img src="https://github.com/user-attachments/assets/a58848b0-c9a9-4c6f-a0aa-01c051dfb611"/>  |  <img src="https://github.com/user-attachments/assets/d39b871f-2554-4f71-b211-d06372f67ae9"/>  |
<img width="2340" height="992" alt="image" src="https://github.com/user-attachments/assets/b494cd0d-5503-4b7d-8a6f-cb86adefc4e1" />

</details>


## Development

See [BUILDING.md](BUILDING.md) for build setup and the [build-and-validate guide](.agents/skills/build-and-validate/SKILL.md) for testing and Android instrumentation.
See [CONTRIBUTING.md](CONTRIBUTING.md) to report issues, ask questions, or contribute.

## Help and support 
To report any bugs to help improve XtMapper please create an issue at https://github.com/Xtr126/XtMapper/issues

To share your thoughts on XtMapper or ask any questions please create a post at https://github.com/Xtr126/XtMapper/discussions

## Using on Waydroid

See the [Waydroid setup guide](https://xtr126.github.io/XtMapper-docs/waydroid/1-overview/)
and the [Waydroid capture documentation](https://xtr126.github.io/XtMapper-docs/developer/waydroid-capture/) for the backend,
supported startup modes, and device validation status.

## Using Virtual Desktop (Compound)

On Android 12+ (including Wayland/compositor environments such as Droidloom where `/dev/input/event*` or `SYSTEM_ALERT_WINDOW` may not be exposed inside the container), XtMapper embeds the shared `Xtr126/Compound-desktop` desktop module (`compound-desktop`) to host target apps in virtual-display windows with in-window keymapping, per-window Keymap Editor/HUD overlays, profile switching, and fullscreen controls. See the [Virtual Desktop documentation](https://xtr126.github.io/XtMapper-docs/features/virtual_desktop/).

## Credits
|  |  |
| --- | --- |
| [@Xtr126](https://github.com/Xtr126) | Project creator and primary maintainer; core input mapping, editor, and service implementation |
| [@SoufianoDev](https://github.com/SoufianoDev) | **Secondary maintainer**; Kotlin migration, codebase improvements, bug fixes, and translation updates |

See [CONTRIBUTORS.md](CONTRIBUTORS.md) for the full contributor and translator list.

See [CREDITS.md](CREDITS.md) for third-party code, libraries, assets, and copyright.

[<img src="https://gitlab.com/IzzyOnDroid/repo/-/raw/master/assets/IzzyOnDroid.png"
     alt="Get it on IzzyOnDroid"
     height="80">](https://apt.izzysoft.de/fdroid/index/apk/xtr.keymapper)
