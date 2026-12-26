#!/usr/bin/env python3
"""Independent reference encoder for RENTPDF v1, no Android dependencies."""
from pathlib import Path
import json, hashlib, zipfile, struct, zlib, uuid

OUT = Path(__file__).resolve().parents[1] / 'docs/fixtures'
OUT.mkdir(exist_ok=True, parents=True)
def u(n): return str(uuid.UUID(int=n))
def canonical(x):
    if x is None: return 'null'
    if isinstance(x,bool): return 'true' if x else 'false'
    if isinstance(x,int): return str(x)
    if isinstance(x,str):
        return '"' + ''.join('\\'+c if c in '"\\' else '\\u%04x'%ord(c) if ord(c)<32 else c for c in x) + '"'
    if isinstance(x,list): return '['+','.join(map(canonical,x))+']'
    if isinstance(x,dict): return '{'+','.join(canonical(k)+':'+canonical(x[k]) for k in sorted(x))+'}'
    raise TypeError(type(x))
def enc(x): return canonical(x).encode('utf-8')
def h(x): return hashlib.sha256(x).hexdigest()
def png(color, transparent):
    w,hgt=48,24
    def chunk(t,v):return struct.pack('>I',len(v))+t+v+struct.pack('>I',zlib.crc32(t+v)&0xffffffff)
    rows=[]
    for y in range(hgt):
        row=bytearray([0])
        for x in range(w):
            a=255 if not transparent or 5 < x < 42 and abs(y-(x%13+5))<2 else 0
            row+=bytes([*color,a])
        rows.append(row)
    return b'\x89PNG\r\n\x1a\n'+chunk(b'IHDR',struct.pack('>IIBBBBB',w,hgt,8,6,0,0,0))+chunk(b'IDAT',zlib.compress(b''.join(rows)))+chunk(b'IEND',b'')
T='2026-01-02T03:04:05Z'
photo=png((0,127,131),False);ph=h(photo);path=f'photos/{ph}.img'
item=dict(id=u(5),logicalId='FLOOR',kind='FLOOR',name='',condition='GOOD',comment='Test "quote" / Ää – Ω – Україна\n🙂',damageSize='',needsRepair=False,repairCost='',repairDue='',repairStatus='',photos=[dict(id=u(7),path=path,sha256=ph,addedAt=T,captureMetadata=None)])
inspection=dict(id=u(3),propertyId=u(2),kind='MOVE_IN',propertyName='Étalon – Helsinki',address='Example 1',owner='Ada Example',tenant='Bo Example',createdAt=T,rooms=[dict(id=u(4),sourceId=u(6),kind='KITCHEN',name='',items=[item])],records=[])
doc=dict(inspection=inspection,baseline=None,annotations=[],attachments=[],history=[dict(id=u(8),at=T,action='CREATE',parentSha256=None)])
people=dict(participants=[dict(id=u(n),name=name,role=role,customRole='') for n,name,role in [(11,'Ada Example','OWNER'),(12,'Bo Example','TENANT'),(13,'C. Example','WITNESS')]])
def make(filename, signed=(), revision=1, altered=False, conflict=False):
    import copy
    d=copy.deepcopy(doc)
    if altered:d['inspection']['rooms'][0]['items'][0]['comment']='Different revision'
    payload=dict(documentId=u(1),revision=revision,document=d,participants=people)
    content=h(enc(payload))
    manifest=dict(formatVersion=1,documentId=u(1),revision=revision,contentSha256=content,createdAt=T,title=inspection['propertyName'],ready=True,sent=True,lifecycle='ACTIVE')
    files={path:photo,'manifest.json':enc(manifest),'document.json':enc(d),'participants.json':enc(people)}
    decisions=[]
    for n in signed:
        sid=u(100+n+(100 if conflict else 0));p=f'signatures/{sid}.png'
        sig=png((25,50,60+n),True);files[p]=sig
        decisions.append(dict(id=sid,participantId=u(n),documentId=u(1),revision=revision,contentSha256=content,decision='SIGN',acknowledged=True,at=T,reason='',path=p,sha256=h(sig)))
    files['signatures.json']=enc(dict(decisions=decisions))
    files['checksums.json']=enc(dict(files={p:h(v) for p,v in files.items()}))
    with zipfile.ZipFile(OUT/filename,'w',zipfile.ZIP_STORED) as z:
        for p,v in sorted(files.items()):
            info=zipfile.ZipInfo(p,(2026,1,2,3,4,4));z.writestr(info,v)
    return payload,content
payload,digest=make('v1-ready.rentpdf')
make('v1-signed-a.rentpdf',(11,))
make('v1-signed-b.rentpdf',(12,13))
make('v1-signed-conflict.rentpdf',(11,),conflict=True)
make('v1-different-revision.rentpdf',(12,),revision=2,altered=True)
(OUT/'canonical-payload.json').write_bytes(enc(payload))
(OUT/'canonical-payload.sha256').write_text(digest+'\n')
print(digest)

# Optional dependency for regenerating the encrypted golden fixture; fixed salt/nonce
# are for this publicly documented fixture only, never production encryption.
try:
    from cryptography.hazmat.primitives.ciphers.aead import AESGCM
except ImportError:
    print("Install cryptography to regenerate v1-encrypted.rentpdf")
else:
    salt=bytes(range(16)); nonce=bytes(range(16,28)); header=b'RENTPDFE1'+salt+nonce
    key=hashlib.pbkdf2_hmac('sha256','Test-ÄΩ-12345'.encode('utf-8'),salt,600000,32)
    ciphertext=AESGCM(key).encrypt(nonce,(OUT/'v1-ready.rentpdf').read_bytes(),header)
    (OUT/'v1-encrypted.rentpdf').write_bytes(header+ciphertext)

# Version 2 reference: one photographed inventory record, retaining the original room photo.
import copy
d2=copy.deepcopy(doc)
doc2_id=u(201)
record_photo=dict(id=u(204),path=path,sha256=ph,addedAt=T,captureMetadata=None)
d2['inspection']['records']=[dict(id=u(202),logicalId=u(203),category='INVENTORY',label='Test refrigerator',
    identifier='',issued='',returned='',reading='',unit='',quantity='1',condition='GOOD',note='Synthetic fixture',
    recordDate='2026-01-02',inventory=dict(inventoryKind='APPLIANCES',manufacturer='Example',model='RX-100',
    serialNumber='A123',barcode='1234567890128',estimatedValue='149.50',valueCurrency='EUR'),photos=[record_photo])]
payload2=dict(documentId=doc2_id,revision=1,document=d2,participants=people)
digest2=h(enc(payload2))
manifest2=dict(formatVersion=2,documentId=doc2_id,revision=1,contentSha256=digest2,createdAt=T,title=inspection['propertyName'],ready=True,sent=True,lifecycle='ACTIVE')
files2={path:photo,'manifest.json':enc(manifest2),'document.json':enc(d2),'participants.json':enc(people),'signatures.json':enc(dict(decisions=[]))}
files2['checksums.json']=enc(dict(files={p:h(v) for p,v in files2.items()}))
with zipfile.ZipFile(OUT/'v2-inventory-ready.rentpdf','w',zipfile.ZIP_STORED) as z:
    for p,v in sorted(files2.items()):
        z.writestr(zipfile.ZipInfo(p,(2026,1,2,3,4,4)),v)
(OUT/'v2-canonical-payload.json').write_bytes(enc(payload2))
(OUT/'v2-canonical-payload.sha256').write_text(digest2+'\n')
print(digest2)
