import os

drawables = {
    "bg_white_rounded_bottom.xml": """<?xml version="1.0" encoding="utf-8"?>
<shape xmlns:android="http://schemas.android.com/apk/res/android" android:shape="rectangle">
    <solid android:color="#FFFFFF" />
    <corners android:bottomLeftRadius="32dp" android:bottomRightRadius="32dp" />
</shape>""",
    
    "bg_illustration_rounded.xml": """<?xml version="1.0" encoding="utf-8"?>
<shape xmlns:android="http://schemas.android.com/apk/res/android" android:shape="rectangle">
    <solid android:color="#E0F2F1" />
    <corners android:radius="24dp" />
</shape>""",

    "ic_medical_cross.xml": """<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="24dp" android:height="24dp" android:viewportWidth="24.0" android:viewportHeight="24.0">
    <path android:fillColor="#FF000000" android:pathData="M19,3H5C3.9,3 3,3.9 3,5V19C3,20.1 3.9,21 5,21H19C20.1,21 21,20.1 21,19V5C21,3.9 20.1,3 19,3ZM17,13H13V17H11V13H7V11H11V7H13V11H17V13Z"/>
</vector>""",

    "shape_menu_icon_bg_green.xml": """<?xml version="1.0" encoding="utf-8"?>
<shape xmlns:android="http://schemas.android.com/apk/res/android" android:shape="oval">
    <solid android:color="#E8F5E9" />
</shape>""",

    "shape_menu_icon_bg_blue.xml": """<?xml version="1.0" encoding="utf-8"?>
<shape xmlns:android="http://schemas.android.com/apk/res/android" android:shape="oval">
    <solid android:color="#E3F2FD" />
</shape>""",

    "shape_menu_icon_bg_purple.xml": """<?xml version="1.0" encoding="utf-8"?>
<shape xmlns:android="http://schemas.android.com/apk/res/android" android:shape="oval">
    <solid android:color="#F3E5F5" />
</shape>""",

    "shape_menu_icon_bg_orange.xml": """<?xml version="1.0" encoding="utf-8"?>
<shape xmlns:android="http://schemas.android.com/apk/res/android" android:shape="oval">
    <solid android:color="#FFF3E0" />
</shape>""",

    "shape_menu_icon_bg_red.xml": """<?xml version="1.0" encoding="utf-8"?>
<shape xmlns:android="http://schemas.android.com/apk/res/android" android:shape="oval">
    <solid android:color="#FFEBEE" />
</shape>"""
}

res_dir = r"d:\PROGRAM\PROJECT\Mad_project\MediGuard_MAD\app\src\main\res\drawable"
os.makedirs(res_dir, exist_ok=True)

for name, content in drawables.items():
    with open(os.path.join(res_dir, name), "w") as f:
        f.write(content)

print("Created 8 missing drawables.")
