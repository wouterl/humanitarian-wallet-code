import re
import subprocess
import time
from csv import excel
from pathlib import Path

JAR_PATH = Path("../emu/target/emu-1.0-SNAPSHOT.jar")


def run_raw(args: list[str]):
    print(f"running transaction with args: {args}")
    proc = subprocess.run(["java", "-jar", JAR_PATH.name] + args,
                          capture_output=True, cwd=JAR_PATH.parent)

    if proc.returncode != 0:
        print(f"failed executing command: {args}")
        print(f"error: {proc.stderr}")
        raise RuntimeError()

    return proc.stdout.decode('utf-8')


def parse_raw_result(stdout: str):
    elapsed = re.findall(r"elapsed: ([0-9.]+) ms", stdout)[0]
    sent = re.findall(r"bytes sent for every round: ([0-9.]+)\b", stdout)[0]
    received = re.findall(r"bytes received for every round: ([0-9.]+)\b", stdout)[0]
    return float(elapsed), int(sent), int(received)


def run_naive(capacity: int, round: int, measure_transfer: bool = False, physical_card: bool = False):
    samples = []

    args = [f"--capacity={capacity}", "naive", "1"]
    if physical_card:
        args.append("--use-physical-card")
    if measure_transfer:
        args.append("--measure-transfer-time")

    for i in range(round):
        result = run_raw(args)
        samples.append(parse_raw_result(result))

    return samples


def run_recursive(depth: int, round: int, measure_transfer: bool = False, physical_card: bool = False):
    samples = []

    args = [f"--tree-depth={depth}", "recursive", "1"]
    if physical_card:
        args.append("--use-physical-card")
    if measure_transfer:
        args.append("--measure-transfer-time")

    for i in range(round):
        result = run_raw(args)
        parsed_result = parse_raw_result(result)
        samples.append(parsed_result)
        print(f"elapsed: {parsed_result[0]} ms")
        time.sleep(5)

    return samples


def run_naive_all():
    all = {}

    rounds = 10
    capacities = [4096, 8192, 16384, 32768, 65535]

    with open(f"naive.{int(time.time())}.csv", mode="w", encoding="utf-8") as out:
        out.write(f"capacity, elapsed_mean, sent, recv, "
                  f"{', '.join(f'elapsed{i}' for i in range(rounds))}\n")

        for capacity in capacities:
            samples = run_naive(capacity, rounds, False, True)
            all[capacity] = samples

            res = samples
            out.write(f"{capacity}, {sum(t[0] for t in res) / rounds}, "
                      f"{res[0][1]}, {res[0][2]}, "
                      f"{', '.join(f'{res[i][0]}' for i in range(rounds))}\n")

    return all


def run_recursive_all():
    all = {}

    rounds = 10
    # depth_list = [12, ]
    depth_list = [12, 13, 14, 15, 16]

    with open(f"recursive.{int(time.time())}.csv", mode="w", encoding="utf-8") as out:
        out.write(f"depth, elapsed_mean, sent, recv, "
                  f"{', '.join(f'elapsed{i}' for i in range(rounds))}\n")

        for depth in depth_list:
            samples = run_recursive(depth, rounds, True, True)
            all[depth] = samples

            res = samples
            out.write(f"{depth}, {sum(t[0] for t in res) / rounds}, "
                      f"{res[0][1]}, {res[0][2]}, "
                      f"{', '.join(f'{res[i][0]}' for i in range(rounds))}\n")

    return all



if __name__ == '__main__':
    run_recursive_all()
