#!/usr/bin/env python3
"""Independent v3 reference encoder; input is the published v1 fixture, no Android dependency."""
from pathlib import Path
import copy, hashlib, json, zipfile, uuid

out=Path(__file__).resolve().parents[1]/'docs/fixtures'
with zipfile.ZipFile(out/'v1-ready.rentpdf') as z:
    source={n:z.read(n) for n in z.namelist()}
with zipfile.ZipFile(out/'v1-signed-b.rentpdf') as z:
    signature=z.read(next(n for n in z.namelist() if n.startswith('signatures/')))
# Exactly the same canonical rule as the platform-independent v1 specification:
# every C0 control is encoded as lowercase \uXXXX, never short JSON escapes.
def canonical(v):
    if v is None:return "null"
    if isinstance(v,bool):return "true" if v else "false"
    if isinstance(v,int):return str(v)
    if isinstance(v,str):
        return '"' + ''.join('\\'+c if c in '"\\' else '\\u%04x'%ord(c) if ord(c)<32 else c for c in v) + '"'
    if isinstance(v,list):return '['+','.join(map(canonical,v))+']'
    if isinstance(v,dict):return '{'+','.join(canonical(k)+':'+canonical(v[k]) for k in sorted(v))+'}'
    raise TypeError(type(v))
def enc(v):return canonical(v).encode('utf-8')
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
def make(name,signers=(),recipient=None,collision=False,document=doc,participants=people,manifest=base,include_assets=True):
    m=copy.deepcopy(manifest)
    if recipient is not None:m['recipientId']=u(recipient)
    files={p:v for p,v in source.items() if include_assets and p.startswith(('photos/','annotations/','attachments/'))}
    files.update({'manifest.json':enc(m),'document.json':enc(document),'participants.json':enc(participants)})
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


# Lease example without inspection observations; both parties signed on different devices.
lease_doc=copy.deepcopy(doc)
lease_doc['inspection'].update(id=u(601),kind='CUSTOM',rooms=[],records=[],observedDate='2026-01-02')
lease_doc['leaseAgreement']=dict(propertyType='Apartment',area='45',ownerContact='Example landlord contact',
    tenantContact='Example tenant contact',start='2026-02-01',end='2027-01-31',rent='750.00',
    currency='EUR',deposit='1500.00',payment='Monthly transfer',utilities='Water included',
    termination='As agreed',terms='Synthetic terms\nNo legal interpretation.')
lease_people=dict(participants=people['participants'][:2])
lease_manifest=copy.deepcopy(base)
lease_manifest.update(documentId=u(600),documentType='LEASE')
lease_payload=dict(documentId=lease_manifest['documentId'],revision=1,document=lease_doc,participants=lease_people)
lease_manifest['contentSha256']=h(enc(lease_payload))
(out/'v3-lease-canonical-payload.json').write_bytes(enc(lease_payload))
(out/'v3-lease-canonical-payload.sha256').write_text(lease_manifest['contentSha256']+'\n')
make('v3-lease-signed.rentpdf',(11,12),document=lease_doc,participants=lease_people,manifest=lease_manifest,include_assets=False)
print(lease_manifest['contentSha256'])
