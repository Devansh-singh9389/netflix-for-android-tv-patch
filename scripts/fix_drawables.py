import os, re

fixed = []
remaining = []
for entry in os.scandir('res'):
    if entry.is_dir() and entry.name.startswith('drawable'):
        for f in os.scandir(entry.path):
            if f.name.endswith('.xml'):
                with open(f.path, 'r', encoding='utf-8', errors='replace') as fh:
                    c = fh.read()
                if '@null' not in c:
                    continue
                new_c = c
                if '<bitmap' in new_c and 'android:src="@null"' in new_c and '<selector' not in new_c and '<layer-list' not in new_c:
                    new_c = (
                        '<?xml version="1.0" encoding="utf-8"?>\n'
                        '<shape xmlns:android="http://schemas.android.com/apk/res/android">\n'
                        '    <solid android:color="@android:color/transparent" />\n'
                        '</shape>\n'
                    )
                else:
                    new_c = new_c.replace('android:drawable="@null"', 'android:drawable="@android:color/transparent"')
                    new_c = re.sub(r'<nine-patch\b[^>]*android:src="@null"[^>]*/>', '<shape><solid android:color="@android:color/transparent" /></shape>', new_c)
                    new_c = re.sub(r'<bitmap\b[^>]*android:src="@null"[^>]*/>', '<shape><solid android:color="@android:color/transparent" /></shape>', new_c)
                if '@null' in new_c:
                    remaining.append(f.path)
                    print('STILL HAS @null:', f.path)
                    print(new_c)
                else:
                    with open(f.path, 'w', encoding='utf-8') as fh:
                        fh.write(new_c)
                    fixed.append(f.path)

print(f'Fixed {len(fixed)} files, remaining with @null: {len(remaining)}')
