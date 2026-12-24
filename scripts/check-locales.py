from pathlib import Path
import re
import xml.etree.ElementTree as ET

root = Path(__file__).resolve().parents[1] / 'app/src/main/res'
languages = 'en fi ru et sv nb da it fr es de pl lt lv nl pt cs sk hu ro bg hr sl el uk'.split()
def catalog(lang):
    path = root / ('values' if lang == 'en' else 'values-' + lang) / 'strings.xml'
    entries = ET.parse(path).getroot().findall('string')
    result = {entry.attrib['name']: entry.text or '' for entry in entries}
    assert len(result) == len(entries), f'{lang}: duplicate keys'
    assert all(value.strip() for value in result.values()), f'{lang}: empty values'
    assert result['app_name'] == 'RentPDF', f'{lang}: outdated brand'
    return result
base = catalog('en')
for lang in languages:
    localized = catalog(lang)
    assert localized.keys() == base.keys(), f'{lang}: missing or extra keys'
    for key, text in localized.items():
        assert sorted(re.findall(r'%\d+\$[sd]', text)) == sorted(re.findall(r'%\d+\$[sd]', base[key])), f'{lang}: incorrect placeholders: {key}'
print(f'{len(languages)} languages × {len(base)} strings verified')
