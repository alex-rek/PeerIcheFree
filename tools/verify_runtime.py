"""Verify the runtime actually used by Gradle, without accessing the network."""
import hashlib,json,pathlib,subprocess,sys
root=pathlib.Path(__file__).resolve().parents[1]
lock=json.loads((root/'dependencies.lock.json').read_text(encoding='utf-8'))
if '--source' in sys.argv:
    path=root/'third_party/foxlet'
    actual=subprocess.check_output(['git','rev-parse','HEAD'],cwd=path,text=True).strip()
    if actual!=lock['source_commit']: raise SystemExit('Unexpected Foxlet source commit')
    subprocess.run(['git','diff','--quiet','HEAD'],cwd=path,check=True)
    print('Verified pinned Foxlet source',actual)
else:
    path=root/'third_party/maven/io/github/yinvoke/foxlet-translate'/lock['version']/('foxlet-translate-'+lock['version']+'.aar')
    if not path.is_file(): raise SystemExit('Run python tools/fetch_runtime.py first')
    if path.stat().st_size!=lock['size'] or hashlib.sha256(path.read_bytes()).hexdigest()!=lock['sha256']:
        raise SystemExit('Foxlet runtime differs from dependencies.lock.json')
    print('Verified pinned Foxlet AAR')
