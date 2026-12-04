# Approved launcher artwork

`volume_down.png` is the purple/blue one-wave icon; `volume_up.png` is the cyan/blue two-wave icon. Both are 887 x 887 transparent PNGs cropped from the user-approved pair. Only exterior specks were removed; retained source pixels are unchanged.

Launcher resources use distinct `ic_volume_down` and `ic_volume_up` names, leaving the original `drawable/ic_down.xml` and `drawable/ic_up.xml` without resource-name conflicts. Legacy mipmaps use 48, 72, 96, 144 and 192 pixels for mdpi through xxxhdpi. Adaptive foregrounds use the complete approved tile, scaled uniformly to 54dp within a transparent 108dp canvas, preserving the artwork under launcher masks. No monochrome redesign is supplied.
