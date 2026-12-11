"""Fetch the pinned prototype AAR; no model downloads and no system-wide installation."""
import hashlib,json,pathlib,urllib.request
ROOT=pathlib.Path(__file__).resolve().parents[1]
lock=json.loads((ROOT/'dependencies.lock.json').read_text(encoding='utf-8'))
folder=ROOT/'third_party/maven/io/github/yinvoke/foxlet-translate'/lock['version']
folder.mkdir(parents=True,exist_ok=True)
target=folder/('foxlet-translate-'+lock['version']+'.aar')
def valid(path):
    return path.is_file() and path.stat().st_size==lock['size'] and hashlib.sha256(path.read_bytes()).hexdigest()==lock['sha256']
if not valid(target):
    partial=target.with_suffix('.part')
    try:
        req=urllib.request.Request(lock['url'],headers={'User-Agent':'PeerIcheFree-bootstrap'})
        with urllib.request.urlopen(req,timeout=60) as reply, partial.open('wb') as out:
            while chunk:=reply.read(1024*1024): out.write(chunk)
        if not valid(partial): raise RuntimeError('Foxlet AAR checksum or size mismatch')
        partial.replace(target)
    finally: partial.unlink(missing_ok=True)
(folder/('foxlet-translate-'+lock['version']+'.pom')).write_text('<project><modelVersion>4.0.0</modelVersion><groupId>io.github.yinvoke</groupId><artifactId>foxlet-translate</artifactId><version>0.5.0</version><packaging>aar</packaging><licenses><license><name>MIT and MPL-2.0; see embedded notices</name></license></licenses></project>',encoding='utf-8')
print('Verified Foxlet',lock['version'],lock['sha256'])
