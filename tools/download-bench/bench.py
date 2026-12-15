"""Loopback only. Usage and test adapters in README.md."""
import http.server, threading, re, os, subprocess, time, tempfile, sys
from pathlib import Path
class Server(http.server.ThreadingHTTPServer):
    def handle_error(self, request, client_address):
        if not isinstance(sys.exc_info()[1], (BrokenPipeError, ConnectionResetError)):
            super().handle_error(request,client_address)
    def get_request(self):
        conn, addr = super().get_request()
        self.connections += 1
        conn.setsockopt(6,1,1)
        # Delay each new socket independently, including its first request.
        return conn,addr
class Handler(http.server.BaseHTTPRequestHandler):
    protocol_version='HTTP/1.1'
    def setup(self):
        super().setup()
        time.sleep(.030)
    def log_message(self,*args): pass
    def do_GET(self):
        s=self.server
        with s.lock:
            s.active+=1
            s.peak=max(s.active,s.peak)
            s.requests+=1
        try:
            time.sleep(float(os.getenv('REQUEST_MS','25'))/1000)
            m=re.fullmatch(r'bytes=(\d+)-(\d*)',self.headers.get('Range',''))
            n=len(s.data)
            if s.mode=='ignore': m=None
            a,b=(int(m[1]),min(int(m[2] or n-1),n-1)) if m else (0,n-1)
            s.starts.append(a)
            self.send_response(206 if m else 200)
            if m:self.send_header('Content-Range',f'bytes {a}-{b}/{n}')
            if s.mode=='tag':self.send_header('ETag','"fixture"')
            if s.mode=='date':self.send_header('Last-Modified','Sun, 06 Nov 1994 08:49:37 GMT')
            self.send_header('Content-Length',str(b+1-a))
            self.end_headers()
            for i in range(a,b+1,65536):
                chunk=s.data[i:min(i+65536,b+1)]
                self.wfile.write(chunk)
                with s.lock:s.sent+=len(chunk)
        except (BrokenPipeError, ConnectionResetError):pass
        finally:
            with s.lock:s.active-=1
s=Server(('127.0.0.1',0),Handler)
s.lock=threading.Lock()
s.active=0
s.sent=s.requests=s.connections=s.peak=0
s.starts=[]
threading.Thread(target=s.serve_forever,daemon=True).start()
port=str(s.server_port)
print('mode MiB client seconds MB/s CPU_s RSS_KiB disk_KiB requests connections peak sent_bytes retries')
media=os.getenv("MEDIA_DIR")
cases=[("tag",p) for p in sorted(Path(media).glob("*")) if p.suffix in (".mp4",".m4a",".webm")] if media else [('tag',12),('tag',48),('date',12),('none',12),('ignore',12)]
if os.getenv('TAG_ONLY'):cases=cases[:2]
assert cases
for mode,size in cases:
    s.data=size.read_bytes() if media else (bytes(range(251))*((size<<20)//251+1))[:size<<20]
    s.mode=mode
    for engine in sys.argv[1:]:
        if engine=='giga' and mode=='ignore':continue
        if engine=='yt' and mode!='tag':continue
        if engine=='kill' and (mode,size)!=('tag',12):continue
        with tempfile.TemporaryDirectory() as td:
            path=Path(td)/('output.mp4' if engine=='yt' else 'track.part')
            def native(which):return ['java','-cp',os.environ['CP'],'webtor.app.BenchKt',port,which,td]
            if engine=='kill':
                assert subprocess.run(native('kill'),stdout=subprocess.DEVNULL).returncode==77
                time.sleep(.2)
            s.sent=s.requests=s.connections=s.peak=0
            s.starts=[]
            url=f'http://127.0.0.1:{port}/fixture'
            cmd=native('shared' if engine=='kill' else engine)
            if engine=='yt':cmd=[sys.executable,'-m','yt_dlp','--ignore-config','--quiet','--no-part','--force-generic-extractor','--no-progress','-o',str(path),url]
            if engine=='giga':cmd=['java','-cp',os.environ['CP'],'us.shandian.giga.get.DownloadMission',url,str(path),str(len(s.data))]
            start=time.monotonic()
            with open(Path(td)/'log','wb') as log:
                p=subprocess.Popen(cmd,stdout=log)
                rss=0
                while True:
                    pid,status,r=os.wait4(p.pid,os.WNOHANG)
                    if pid:break
                    try:stat=Path(f'/proc/{p.pid}/status').read_text()
                    except (FileNotFoundError, ProcessLookupError):continue
                    match=re.search(r'VmRSS:\s+(\d+)',stat)
                    if match:rss=max(rss,int(match[1]))
                    time.sleep(.01)
                p.returncode=os.waitstatus_to_exitcode(status)
            t=time.monotonic()-start
            assert status==0 and path.read_bytes()==s.data,(cmd,status)
            if engine=='kill':assert min(s.starts)>0 and s.sent<len(s.data)
            retries=(Path(td)/'log').read_text().count('retry=')
            print(mode,size.name if media else size,engine,round(t,3),round((s.sent if engine=="kill" else len(s.data))/t/1e6,2),round(r.ru_utime+r.ru_stime,3),rss,r.ru_oublock//2,s.requests,s.connections,s.peak,s.sent,retries,flush=True)
s.shutdown()
