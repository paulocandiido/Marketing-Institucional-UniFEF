#!/usr/bin/env python3
"""Validate public DoH responses; NSS and /etc/hosts are not DNS ownership evidence."""
import ipaddress
import json
import sys

HOST = "vps73354.publiccloud.com.br"
IPV4 = "179.188.193.35"


def addresses(response, record_type):
    if not isinstance(response, dict) or type(response.get("Status")) is not int or response["Status"] != 0:
        raise ValueError("consulta DNS publica sem resposta de sucesso")
    if response.get("TC") is not False:
        raise ValueError("resposta DNS truncada ou sem indicacao de integridade")
    questions = response.get("Question")
    if not isinstance(questions, list) or len(questions) != 1:
        raise ValueError("pergunta DNS ausente ou ambigua")
    question = questions[0]
    if not isinstance(question, dict) or question.get("name", "").lower().rstrip(".") != HOST or question.get("type") != record_type:
        raise ValueError("resposta DNS para outro nome ou tipo")
    answer = response.get("Answer", [])
    if not isinstance(answer, list):
        raise ValueError("lista de respostas DNS invalida")
    result = set()
    for record in answer:
        if not isinstance(record, dict) or record.get("name", "").lower().rstrip(".") != HOST or record.get("type") != record_type:
            raise ValueError("registro DNS inesperado; conferir destino antes de instalar")
        address = ipaddress.ip_address(record.get("data", ""))
        if address.version != (4 if record_type == 1 else 6):
            raise ValueError("familia de endereco DNS divergente")
        result.add(str(address))
    return result


def validate(ipv4, ipv6):
    if addresses(ipv4, 1) != {IPV4}:
        raise ValueError("DNS A publico nao corresponde exclusivamente a VPS conferida")
    if addresses(ipv6, 28):
        raise ValueError("existe IPv6 publico ainda nao conferido para esta VPS")


def load(path):
    with open(path, "rb") as source:
        data = source.read(65537)
    if len(data) > 65536:
        raise ValueError("resposta DNS maior que o limite")
    return json.loads(data)


def main():
    if len(sys.argv) != 3:
        raise ValueError("informe as respostas publicas A e AAAA")
    validate(load(sys.argv[1]), load(sys.argv[2]))
    print(f"DNS publico conferido: {HOST} -> {IPV4}")


if __name__ == "__main__":
    try:
        main()
    except (ValueError, OSError, TypeError, AttributeError) as failure:
        print(f"Conferencia DNS interrompida: {failure}", file=sys.stderr)
        sys.exit(1)
