#!/usr/bin/env python3
"""Independent v3 reference encoder; input is the published v1 fixture, no Android dependency."""
from pathlib import Path
import copy, hashlib, json, zipfile, uuid

out=Path(__file__).resolve().parents[1]/'docs/fixtures'
with zipfile.ZipFile(out/'v1-ready.rentpdf') as z:
    source={n:z.read(n) for n in z.namelist()}
with zipfile.ZipFile(out/'v1-signed-b.rentpdf') as z:
    signature=z.read(next(n for n in z.namelist() if n.startswith('signatures/')))
def enc(v): return json.dumps(v,ensure_ascii=False,sort_keys=True,separators=(',',':')).encode()
def h(v): return hashlib.sha256(v).hexdigest()
def u(n): return str(uuid.UUID(int=n))
doc=json.loads(source['document.json'])
doc['signingPolicy']='ONE_DEVICE_PER_PARTICIPANT'
people=json.loads(source['participants.json'])
base=json.loads(source['manifest.json'])
base.update(formatVersion=3,documentId=u(300),documentType='INSPECTION',revision=1)
payload=dict(documentId=base['documentId'],revision=1,document=doc,participants=people)
base['contentSha256']=h(enc(payload))
(out/'v3-canonical-payload.json').write_bytes(enc(payload))
(out/'v3-canonical-payload.sha256').write_text(base['contentSha256']+'\n')
def make(name,signers=(),recipient=None,collision=False):
    m=copy.deepcopy(base)
    if recipient is not None:m['recipientId']=u(recipient)
    files={p:v for p,v in source.items() if p.startswith(('photos/','annotations/','attachments/'))}
    files.update({'manifest.json':enc(m),'document.json':enc(doc),'participants.json':enc(people)})
    decisions=[]
    for n in signers:
        sid=u(400+n); path=f'signatures/{sid}.png'
        files[path]=signature
        decisions.append(dict(id=sid,participantId=u(n),documentId=m['documentId'],revision=1,
            contentSha256=m['contentSha256'],decision='SIGN',acknowledged=True,at=m['createdAt'],
            reason='',path=path,sha256=h(signature),deviceTag=h(('fixture-device-'+str(11 if collision else n)).encode())))
    files['signatures.json']=enc(dict(decisions=decisions))
    files['checksums.json']=enc(dict(files={p:h(v) for p,v in files.items()}))
    with zipfile.ZipFile(out/name,'w',zipfile.ZIP_STORED) as z:
        for p,v in sorted(files.items()):z.writestr(zipfile.ZipInfo(p,(2026,1,2,3,4,4)),v)
make('v3-tenant-invitation.rentpdf',recipient=12)
make('v3-owner-signed.rentpdf',(11,))
make('v3-tenant-signed.rentpdf',(12,))
make('v3-same-device-conflict.rentpdf',(12,),collision=True)
print(base['contentSha256'])
