from pathlib import Path as P
import io,os,gzip,zipfile,tarfile,hashlib,json,zlib,base64,subprocess,concurrent.futures
meta,urls,files,entries,layout,aars=json.loads(P(__file__).with_name('layout.json').read_text())
local=os.getenv('LOCAL')
def sha(b):return hashlib.sha256(b).hexdigest()
def unpack(s):return bytearray(zlib.decompress(base64.b64decode(s)))
ci=P('/tmp/v162/ci' if local else 'ci')
def download(url):
 return subprocess.check_output(['curl','--fail','--silent','--show-error','--location','--retry','3','--max-time','100',url])
def load(n):
 if local and not n.endswith('.gz'):return P('/tmp/v162/bundle',n).read_bytes()
 return download(urls[n])
def aar(n):
 url,h=aars[n]
 b=P('/tmp/v162/maven',n+'.aar').read_bytes() if local else download(url)
 assert sha(b)==h,n
 return zipfile.ZipFile(io.BytesIO(b))
with concurrent.futures.ThreadPoolExecutor(7) as pool:
 jars=dict(zip(aars,pool.map(aar,aars)))
 downloaded=dict(zip(urls,pool.map(load,urls)))
def restore(n):
 native=n=='native/srclibs.tar.gz'
 t=tarfile.open(ci/'native.tar.gz') if native else tarfile.open(fileobj=io.BytesIO(downloaded[n]))
 contents={f.name:t.extractfile(f).read() for f in t if f.isfile()}
 raw=unpack(meta[n])
 with tarfile.open(fileobj=io.BytesIO(raw)) as template:
  for f in template:
   if f.isfile():
    data=dlg.read('dlg-72dfcc858c040c54a6a0b88fcb7e70ee186d3167/'+f.name.split('/dlg/',1)[1]) if native and f.name.startswith('freetype/subprojects/dlg/') else contents[f.name]
    assert len(data)==f.size,f.name
    raw[f.offset_data:f.offset_data+f.size]=data
 t.close()
 if native:return subprocess.run(['gzip','-n'],input=raw,stdout=subprocess.PIPE,check=True).stdout
 return b'\x1f\x8b\x08\x00\x00\x00\x00\x00\x00\xff'+gzip.compress(raw,compresslevel=6,mtime=0)[10:]
dlg=zipfile.ZipFile(io.BytesIO(download('https://codeload.github.com/nyorain/dlg/zip/72dfcc858c040c54a6a0b88fcb7e70ee186d3167')))
output=unpack(layout)
for n,(pos,h) in entries.items():
 if n.endswith("/"):continue
 if n in meta:b=restore(n)
 elif n in downloaded:b=downloaded[n]
 elif h in files:b=P(files[h]).read_bytes()
 elif n.startswith('android/aar-inputs/'):
  _,_,a,path=n.split('/',3);b=jars[a].read(path)
 else:b=(ci/(h+'.jar')).read_bytes()
 assert sha(b)==h,(n,sha(b),h)
 output[pos:pos+len(b)]=b
assert sha(output)=='26b4ec884dc0bc0bf63f0039603f05ec8cf03a074368266b8ec1630beb0d90e1'
print('Source ZIP verified')
if not local:P('CineTor-v162-source.zip').write_bytes(output)
