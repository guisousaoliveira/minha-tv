"""TV LG de mentira, para testar o instalador sem ter uma TV (precisa de `pip install "paramiko<4"`: a 4 não aceita a chave das TVs).

  9991  Key Server: entrega a chave, cifrada com a Passphrase
  9922  SSH do modo desenvolvedor: recebe o .ipk, "instala" e abre o app

  python tv_lg_falsa.py [--ip 127.0.0.1] [--senha A1b2C3] [--modo pronta|sem-chave|recusa] [--registro arquivo]
"""
import argparse, io, json, re, socket, tarfile, threading, time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import logging
import paramiko
from cryptography.hazmat.primitives import serialization as s
from cryptography.hazmat.primitives.asymmetric import rsa

a = argparse.ArgumentParser()
a.add_argument('--ip', default='127.0.0.1')
a.add_argument('--senha', default='A1b2C3')
a.add_argument('--modo', default='pronta')
a.add_argument('--registro')
op = a.parse_args()
logging.getLogger("paramiko").setLevel(logging.CRITICAL)  # quem só olha a porta e sai não é erro
arquivos, instalados = {}, []


def log(*x):
    t = ' '.join(str(i) for i in x)
    print(t, flush=True)
    if op.registro:
        with open(op.registro, 'a', encoding='utf-8') as f:
            f.write(t + '\n')


chave = rsa.generate_private_key(public_exponent=65537, key_size=2048)
# mesmo formato da TV: PEM "RSA PRIVATE KEY" cifrado
pem = chave.private_bytes(s.Encoding.PEM, s.PrivateFormat.TraditionalOpenSSL, s.BestAvailableEncryption(op.senha.encode()))
publica = paramiko.RSAKey.from_private_key(io.StringIO(pem.decode()), password=op.senha)
da_tv = paramiko.RSAKey.generate(2048)


class Chave(BaseHTTPRequestHandler):
    def do_GET(self):
        ok = self.path == '/webos_rsa' and op.modo != 'sem-chave'
        self.send_response(200 if ok else 404)
        self.end_headers()
        if ok:
            log('chave entregue')
            self.wfile.write(pem)

    def log_message(self, *x):
        pass


def conferir(ipk):
    """Abre o .ipk (formato "ar") e acha o id do app dentro dele."""
    if not ipk.startswith(b'!<arch>\n'):
        return None
    i = 8
    while i + 60 <= len(ipk):
        nome, n = ipk[i:i + 16].decode().strip().rstrip('/'), int(ipk[i + 48:i + 58])
        corpo = ipk[i + 60:i + 60 + n]
        if nome.startswith('data.tar'):
            with tarfile.open(fileobj=io.BytesIO(corpo)) as t:
                for m in t.getnames():
                    if m.endswith('appinfo.json') and '/applications/' in m:
                        return json.loads(t.extractfile(m).read())['id']
        i += 60 + n + (n % 2)
    return None


class Porta(paramiko.ServerInterface):
    def get_allowed_auths(self, u):
        return 'publickey'

    def check_auth_publickey(self, u, k):
        ok = u == 'prisoner' and k.get_base64() == publica.get_base64()
        log('entrou como', u) if ok else log('chave recusada')
        return paramiko.AUTH_SUCCESSFUL if ok else paramiko.AUTH_FAILED

    def check_channel_request(self, tipo, n):
        return paramiko.OPEN_SUCCEEDED

    def check_channel_exec_request(self, c, comando):
        threading.Thread(target=rodar, args=(c, comando.decode()), daemon=True).start()
        return True


def rodar(c, cmd):
    time.sleep(0.05)  # deixa o "comando aceito" sair antes da resposta
    log('comando:', cmd[:150])
    cod = 0
    if m := re.match(r'/bin/cat > "(.+)"', cmd):
        b = b''
        while p := c.recv(65536):
            b += p
        arquivos[m.group(1)] = b
        log('recebido:', m.group(1), len(b), 'bytes')
    elif m := re.match(r'/bin/ls -l "(.+)"', cmd):
        c.sendall(f'-rw-r--r-- 1 prisoner prisoner {len(arquivos.get(m.group(1), b""))} Dec 28 12:00 {m.group(1)}\n'.encode())
    elif 'appInstallService/dev/install' in cmd:
        onde = json.loads(re.search(r"'(\{.+\})'", cmd).group(1))['ipkUrl']
        ident = conferir(arquivos.get(onde, b''))
        c.sendall(b'{\n    "subscribed": true,\n    "returnValue": true\n}\n')
        for e in ('installing : 10', 'ipk verified', 'installing : 70'):
            time.sleep(0.3)
            c.sendall(json.dumps({'id': 'com.ares.defaultName', 'statusValue': 22, 'details': {'packageId': ident, 'state': e}}).encode() + b'\n')
        if not ident or op.modo == 'recusa':
            log('INSTALACAO RECUSADA')
            c.sendall(b'{"details":{"errorCode":-5,"reason":"FAILED_IPKG_INSTALL","state":"install failed"}}\n')
        else:
            instalados.append(ident)
            log('INSTALADO:', ident)
            c.sendall(json.dumps({'details': {'packageId': ident, 'state': 'installed'}}).encode() + b'\n')
        while c.recv(1024):  # como o luna-send -i: só sai quando fecham a entrada
            pass
    elif 'applicationManager/launch' in cmd:
        ident = json.loads(re.search(r"'(\{.+\})'", cmd).group(1))['id']
        log('ABERTO:' if ident in instalados else 'NAO ABRIU:', ident)
        c.sendall(b'{"returnValue":true}\n')
    c.send_exit_status(cod)
    c.close()


def atender(sock):
    t = paramiko.Transport(sock)
    t.add_server_key(da_tv)
    try:
        t.start_server(server=Porta())
        canais = []  # guardados: o paramiko fecha o canal que ninguém segura
        while t.is_active():
            canais.append(t.accept(1))
    except (paramiko.SSHException, EOFError, OSError):
        pass


threading.Thread(target=ThreadingHTTPServer((op.ip, 9991), Chave).serve_forever, daemon=True).start()
srv = socket.create_server((op.ip, 9922))
log(f'TV LG de mentira em {op.ip} ({op.modo})')
while True:
    threading.Thread(target=atender, args=(srv.accept()[0],), daemon=True).start()
