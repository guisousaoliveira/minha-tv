"""TV Samsung de mentira, para testar o instalador sem ter uma TV.

Responde como a de verdade nas duas portas que o instalador usa:
  8001   informações da TV (nome, modelo, se o Developer mode está ligado e para qual computador)
  26101  instalação (protocolo do sdb: recebe o arquivo, "instala" e abre o app)
O arquivo recebido é conferido como a TV faria: precisa ser um .wgt assinado e com config.xml.

  python tv_samsung_falsa.py [--ip 127.0.0.1] [--pc 127.0.0.1] [--modo pronta|desligado|outro-pc|reiniciar|recusa] [--registro arquivo]
"""
import argparse, io, json, re, socket, socketserver, struct, threading, time, zipfile
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

a = argparse.ArgumentParser()
a.add_argument('--ip', default='127.0.0.1')
a.add_argument('--pc', default='127.0.0.1')
a.add_argument('--modo', default='pronta')
a.add_argument('--registro')
op = a.parse_args()
arquivos, instalados = {}, []


def log(*x):
    t = ' '.join(str(i) for i in x)
    print(t, flush=True)
    if op.registro:
        with open(op.registro, 'a', encoding='utf-8') as f:
            f.write(t + '\n')


class Info(BaseHTTPRequestHandler):
    def do_GET(self):
        ligado = op.modo != 'desligado'
        pc = '192.168.99.99' if op.modo == 'outro-pc' else op.pc
        d = {'device': {'name': 'TV da Sala (teste)', 'modelName': 'QN55Q60TESTE', 'type': 'Samsung SmartTV', 'OS': 'Tizen',
                        'developerMode': '1' if ligado else '0', 'developerIP': pc if ligado else '0.0.0.0',
                        'ip': op.ip, 'wifiMac': '02:00:00:00:00:01', 'id': 'uuid:teste'},
             'id': 'uuid:teste', 'name': 'TV da Sala (teste)', 'type': 'Samsung SmartTV', 'version': '2.0.25'}
        b = json.dumps(d).encode()
        self.send_response(200)
        self.send_header('Content-Type', 'application/json')
        self.send_header('Content-Length', str(len(b)))
        self.end_headers()
        self.wfile.write(b)

    def log_message(self, *x):
        pass


def conferir(dados):
    """O que a TV olha antes de instalar; devolve o id do app ou o erro."""
    try:
        z = zipfile.ZipFile(io.BytesIO(dados))
    except zipfile.BadZipFile:
        return None, 'pacote quebrado'
    nomes = z.namelist()
    if 'config.xml' not in nomes:
        return None, 'sem config.xml'
    if not ('author-signature.xml' in nomes and 'signature1.xml' in nomes):
        return None, 'sem assinatura'
    m = re.search(r'<tizen:application[^>]*\bid="([^"]+)"', z.read('config.xml').decode('utf-8'))
    return (m.group(1), None) if m else (None, 'sem id de app')


def comando(c):
    """Resposta (em pedaços) de cada comando do sdb."""
    if c.startswith('capability:'):
        cap = {'secure_protocol': 'enabled', 'intershell_support': 'disabled', 'filesync_support': 'pushpull', 'rootonoff_support': 'disabled',
               'zone_support': 'disabled', 'multiuser_support': 'enabled', 'syncwinsz_support': 'enabled', 'usbproto_support': 'disabled',
               'sockproto_support': 'enabled', 'encryption_support': 'disabled', 'log_enable': 'disabled', 'log_path': '/tmp',
               'cpu_arch': 'armv7', 'profile_name': 'tv', 'vendor_name': 'Samsung', 'sdk_toolpath': '/home/owner/share/tmp/sdk_tools',
               'can_launch': 'tv-samsung', 'device_name': 'Tizen', 'platform_version': '5.5', 'product_version': '5.0',
               'sdbd_version': '2.2.31', 'sdbd_plugin_version': '3.7.1_TV_REL', 'sdbd_cap_version': '1.0'}
        t = ''.join(f'{k}:{v}\n' for k, v in cap.items()).encode()
        return [struct.pack('<H', len(t)) + t]
    if 'getduid' in c:
        return [b'XTTKKMB2RCTGE\n']
    m = re.search(r'vd_appinstall\s+(\S+)\s+(\S+)', c)
    if m:
        quem, onde = m.group(1), m.group(2).strip('\0')
        dados = arquivos.get(onde)
        ident, erro = conferir(dados) if dados else (None, f'arquivo {onde} não chegou')
        if op.modo == 'recusa':
            erro = 'recusa pedida no teste'
        if erro:
            log('INSTALACAO RECUSADA:', erro)
            return [f'app_id[{quem}] install start\n'.encode(), f'app_id[{quem}] install failed[118, -4], reason: {erro}\n'.encode()]
        instalados.append(ident)
        log('INSTALADO:', ident, len(dados), 'bytes')
        return [f'app_id[{ident}] install start\n'.encode()] + [f'app_id[{ident}] installing[{p}]\n'.encode() for p in (9, 25, 48, 71, 90, 100)] \
            + [f'app_id[{ident}] install completed\n'.encode(), b'spend time for wascmd is [2113]ms\n']
    m = re.search(r'was_execute\s+(\S+)', c)
    if m:
        ident = m.group(1).strip('\0')
        log('ABERTO:' if ident in instalados else 'NAO ABRIU:', ident)
        return [f'launch app {ident}\napp_id[{ident}] launch start\napp_id[{ident}] launched\n'.encode()]
    return [b'']


class Sdb(socketserver.BaseRequestHandler):
    def ler(self, n):
        b = b''
        while len(b) < n:
            p = self.request.recv(n - len(b))
            if not p:
                raise ConnectionError
            b += p
        return b

    def mandar(self, cmd, x, y, dados=b''):
        c = struct.unpack('<I', cmd)[0]
        self.request.sendall(struct.pack('<6I', c, x, y, len(dados), sum(dados) & 0xffffffff, c ^ 0xffffffff) + dados)

    def handle(self):
        log('conexao de', self.client_address[0])
        canais = {}
        prox = 1
        try:
            while True:
                cmd, x, y, n, _, _ = struct.unpack('<4s5I', self.ler(24))
                dados = self.ler(n) if n else b''
                if cmd == b'CNXN':
                    self.mandar(b'CNXN', 0x01000000, 256 * 1024, b'device::ro.product.name=tv;\0')
                elif cmd == b'OPEN':
                    nome = dados.rstrip(b'\0').decode('utf-8', 'replace')
                    log('pedido:', nome)
                    meu, prox = prox, prox + 1
                    self.mandar(b'OKAY', meu, x)
                    if nome.startswith('sync:'):
                        canais[meu] = {'deles': x, 'b': b'', 'nome': None, 'arq': b''}
                        continue
                    for p in comando(nome):
                        if p:
                            time.sleep(0.25 if b'installing' in p else 0)
                            self.mandar(b'WRTE', meu, x, p)
                    self.mandar(b'CLSE', meu, x)
                elif cmd == b'WRTE':
                    self.mandar(b'OKAY', y, x)
                    if y in canais:
                        self.sincronizar(y, canais[y], dados)
                elif cmd == b'CLSE':
                    if canais.pop(y, None):
                        self.mandar(b'CLSE', y, x)
        except (ConnectionError, OSError, struct.error):
            pass

    def sincronizar(self, meu, c, dados):
        """Recebimento de arquivo (SEND/DATA/DONE), igual ao adb."""
        c['b'] += dados
        while len(c['b']) >= 8:
            ident, n = c['b'][:4], struct.unpack('<I', c['b'][4:8])[0]
            if ident == b'DONE':
                c['b'] = c['b'][8:]
                arquivos[c['nome']] = c['arq']
                log('recebido:', c['nome'], len(c['arq']), 'bytes')
                c['arq'] = b''
                self.mandar(b'WRTE', meu, c['deles'], b'OKAY' + struct.pack('<I', 0))
                continue
            if ident == b'QUIT':
                self.mandar(b'CLSE', meu, c['deles'])
                return
            if len(c['b']) < 8 + n:
                return
            corpo, c['b'] = c['b'][8:8 + n], c['b'][8 + n:]
            if ident == b'SEND':
                c['nome'] = corpo.decode().rsplit(',', 1)[0]
            elif ident == b'DATA':
                c['arq'] += corpo
            elif ident == b'STAT':
                self.mandar(b'WRTE', meu, c['deles'], b'STAT' + struct.pack('<3I', 0o40755, 0, 0))


class Servidor(socketserver.ThreadingTCPServer):
    allow_reuse_address = True
    daemon_threads = True


threading.Thread(target=ThreadingHTTPServer((op.ip, 8001), Info).serve_forever, daemon=True).start()
log(f'TV de mentira em {op.ip} ({op.modo})')
if op.modo in ('desligado', 'reiniciar'):
    threading.Event().wait()
Servidor((op.ip, 26101), Sdb).serve_forever()
