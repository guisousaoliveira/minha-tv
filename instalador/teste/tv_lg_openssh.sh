#!/bin/bash
# A mesma TV LG de mentira, com um servidor SSH de verdade (Linux, como root).
#   ./tv_lg_openssh.sh PASTA nova|antiga   -> 9991 (chave) e 9922 (SSH); "antiga" só aceita ssh-rsa, como as TVs de 2018
set -e
D=$1; mkdir -p $D/www; chmod 755 $D $D/www; id prisoner >/dev/null 2>&1 || useradd -m -p '*' -s /bin/bash prisoner
ssh-keygen -q -t rsa -b 2048 -f $D/tv_host -N ''
openssl genrsa -traditional -aes128 -passout pass:A1b2C3 -out $D/www/webos_rsa 2048 2>/dev/null; chmod 600 $D/www/webos_rsa
ssh-keygen -y -P A1b2C3 -f $D/www/webos_rsa > /etc/ssh/prisoner.pub; chmod 644 /etc/ssh/prisoner.pub
cat > /usr/bin/luna-send-pub <<'L'
#!/bin/bash
echo "$@" >> /tmp/luna-falsa.txt
case "$*" in
  *dev/install*) f=$(sed 's/.*"ipkUrl":"\([^"]*\)".*/\1/' <<< "$*"); head -c 8 "$f" | grep -q '!<arch>' || { echo '{"details":{"reason":"nao e ipk","state":"install failed"}}'; exit; }
    printf '{\n  "returnValue": true\n}\n'; sleep .3; echo '{"details":{"state":"installing : 50"}}'; sleep .3; echo '{"details":{"state":"installed"}}'; cat > /dev/null; echo SAIU >> /tmp/luna-falsa.txt;;
  *) echo '{"returnValue":true}';;
esac
L
chmod 755 /usr/bin/luna-send-pub; mkdir -p /run/sshd /media/developer; chmod 777 /media/developer; : > /tmp/luna-falsa.txt; chmod 666 /tmp/luna-falsa.txt
[ "$2" = antiga ] && X="-o PubkeyAcceptedAlgorithms=ssh-rsa -o HostKeyAlgorithms=ssh-rsa -o KexAlgorithms=diffie-hellman-group14-sha1,ecdh-sha2-nistp256 -o Ciphers=aes128-ctr,aes256-ctr -o MACs=hmac-sha1"
python3 -m http.server 9991 --bind 127.0.0.1 -d $D/www >/dev/null 2>&1 & H=$!
/usr/sbin/sshd -D -f /dev/null -p 9922 -h $D/tv_host -o ListenAddress=127.0.0.1 -o AuthorizedKeysFile=/etc/ssh/prisoner.pub -o PidFile=none $X & P=$!
trap "kill $H $P" EXIT; wait
