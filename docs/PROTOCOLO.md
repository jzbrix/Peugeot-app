# Protocolo Bluetooth "Altran" (MyPeugeot 1.56.1) – Peugeot 308 (2015, rádio SMEG)

Fonte: `com.inetpsa.cd2.altranwrapper.*` e `com.inetpsa.cd2.careasyapps.kernel.transport.bluetooth.*`
(descompilado com jadx) + captura HCI de 2026-12-21.

## Transporte
- O **telemóvel é servidor** RFCOMM (SPP). O carro liga-se a ele.
- UUID: `f7cc5d80-61eb-11e1-b86c-0800200c9a66`, nome do serviço: `SmartApp`.
- Na captura: canal RFCOMM 7 (atribuído pelo Android).

## Trama cifrada (no fio)
```
0x53 0x41 ('SA')  | len (u16 BE) = tamanho do bloco cifrado | AES-128-ECB(clear, padding com zeros até múltiplo de 16) | checksum (1 byte)
```
checksum = (256 - soma(bytes anteriores) % 256) % 256 → soma de toda a trama ≡ 0 (mod 256).

## Trama em claro
```
0x73 0x61 ('sa') | payloadLen (u16 BE) | version (u16) | type (u16) | sequence (u16) | payload | checksum (1 byte)
```
Checksum igual ao anterior, sobre os primeiros payloadLen+10 bytes (soma de payloadLen+11 bytes ≡ 0).

## Chaves (derivadas do VIN)
```
rv = reverse(VIN).bytes          // VIN com 17 caracteres
key[i] = SECRET[i] XOR ((rv[(i+1)%8] % 10) + rv[i%8])     i = 0..15
AUTHENTICATION_SECRET = 65 cd 56 79 fb 4d 7e 98 6d ec 41 22 d9 b5 58 34
MESSAGE_SECRET        = 95 8d c0 7d da 0a 76 03 ac d3 ae ca 28 5c 90 70
```
- messageKey: cifra/decifra as tramas.
- authKey: assina o desafio.

## Tipos (type = ordinal)
| # | Tipo | Sentido | Payload |
|---|------|---------|---------|
| 0 | ERROR_RESPONSE | carro→tel | u16 código (0 desconhecido, 1 versão não suportada, 2 sintaxe) |
| 1 | ACTIVATION | tel→carro | 2 bytes: [0, flags] flags: 1=ativar, 2=apagar viagens, 4=gravar posição |
| 2 | ACTIVATION_ACK | carro→tel | [0, ativado&1] + u16 nº de viagens |
| 3 | AUTH_REQUEST | carro→tel | 32 bytes desafio + u16 tipo rádio (16 SMEG, 32 NAC, 48 RCC, 64 AIO_NAC, 80 AIO_RCC) + [0, flags] (1 ativado, 2 viagens pendentes, 4 a gravar posição) |
| 4 | AUTH_RESPONSE | tel→carro | AES-ECB(desafio, authKey) (32 bytes) + VIN ASCII (17) = 49 bytes |
| 5 | TRIP | carro→tel | ver abaixo |
| 6 | TRIP_ACK | tel→carro | u16 (0 sucesso, 1 validação, 2 falha app) — mesma sequence da viagem |

Fluxo: carro liga → AUTH_REQUEST → AUTH_RESPONSE (mesma sequence/version) → [ACTIVATION → ACTIVATION_ACK] → TRIP* → TRIP_ACK por cada uma.

## TRIP (offsets no payload, big-endian)
| off | tam | campo |
|----|----|------|
| 0 | 4 | nº viagem |
| 4 | 8 | data início |
| 12 | 4 | km início |
| 16 | 1 | qualidade posição início (0 máx, 14 mín, 15 desconhecida) |
| 17 | 4/4/2 | lat/lon início (/100000, -1 = n.d.), altitude |
| 27 | 8 | data fim |
| 35 | 4 | km fim |
| 39 | 1 | qualidade posição fim |
| 40 | 4/4/2 | lat/lon/alt fim |
| 50 | 4/4 | lat/lon destino |
| 58 | 4 | consumo |
| 62 | 4 | km até revisão |
| 66 | 2 | dias até revisão |
| 68 | 1 | revisão ultrapassada |
| 69 | 1 | nível combustível |
| 70 | 2 | autonomia |
| 72 | 1 | outra energia (0 nenhuma, 1 GPL, 2 eletricidade, 3 hidrogénio) |
| 73 | 2/2 | nível/autonomia outra energia |
| 77 | 32 | misc |
| 109 | 2+n | morada fim |
| … | 2+n | morada destino |
