import matplotlib.pyplot as plt
from matplotlib.ticker import MultipleLocator, FixedLocator

BASE_X = [1, 2, 3, 4, 5]
X_MAJOR_TICKS = [2 ** (11 + x) for x in BASE_X]
X_MAJOR_TICKS[-1] = X_MAJOR_TICKS[-1] - 1

Y_BASE = 1000


def parse_data(filename: str):
    with open(filename, "r", encoding="utf-8") as source:
        raw = source.readlines()[1:]
        raw = [[int(float(x.strip())) for x in line.split(',')] for line in raw]

        data = [[value / Y_BASE for value in series[4:]] for series in raw]
        title = [series[0] for series in raw]
        mean = [series[1] / Y_BASE for series in raw]

        sent = [series[2] for series in raw]
        received = [series[3] for series in raw]

        return {"cap": title, "mean": mean, "sent": sent, "recv": received, "data": data}


def plot_time_comprehensive(filename: str, transfer_filename: str,
                            label: str, transfer_label: str):
    fig, axis = plt.subplots()
    axis.grid(visible=True, which="major", axis="y")
    axis.yaxis.set_minor_locator(MultipleLocator(5000/Y_BASE))
    axis.set_ylim(0, 160000/Y_BASE)

    def do_plot(data, label: str, color: str, line_style, sym: str):
        bp = axis.boxplot(x=data["data"], widths=0.25, notch=False, patch_artist=True, sym=sym)
        for box in bp["boxes"]:
            box.set_facecolor(color)
            box.set_edgecolor(color)
        for flier in bp["fliers"]:
            flier.set_markerfacecolor(color)
            flier.set_markeredgecolor(color)
        axis.plot([s + 1 for s in range(len(data["data"]))], data["mean"], label=label, color=color,
                  linestyle=line_style)

    do_plot(parse_data(filename), label, "#F98603", "solid", "k+")
    do_plot(parse_data(transfer_filename), transfer_label, "#C41F35", "dashed", "ko")

    axis.xaxis.set_major_locator(FixedLocator(BASE_X))
    axis.set_xticklabels(X_MAJOR_TICKS)

    axis.legend(loc=2)

    plt.xlabel(r"$\it{number\ of\ household}$", fontsize=14)
    plt.ylabel(r"$\it{time\ in\ s}$", fontsize=14)

    fig.tight_layout()

    return plt


def plot_transfer_comprehensive(filename: str, label: str, line_legend_loc: int, bar_legend_loc: int):
    data = parse_data(filename)

    fig, axis = plt.subplots()
    secondary_axis = axis.twinx()
    secondary_axis.set_ylim(5, 310)
    axis.set_ylim(0, 100000/Y_BASE)

    axis.grid(visible=True, which="major", axis="y")
    axis.yaxis.set_minor_locator(MultipleLocator(5000/Y_BASE))
    secondary_axis.yaxis.set_minor_locator(MultipleLocator(10))

    secondary_axis.set_ylabel(r"$\it{data\ transferred\ in\ kB}$", fontsize=14)

    secondary_axis.bar([x - 0.25 / 2 for x in BASE_X], [f / 1000 for f in data["sent"]],
                       0.25, label="sent", color="#00BB6a")
    secondary_axis.bar([x + 0.25 / 2 for x in BASE_X], [f / 1000 for f in data["recv"]],
                       0.25, label="received", color="#F8B600", hatch="///", edgecolor="#754853A0")

    # plot the transfer time graph first
    axis.plot([s + 1 for s in range(len(data["data"]))], data["mean"], label=label, color="#000000",
              linestyle="dashed")
    axis.set_ylabel(r"$\it{time\ in\ s}$", fontsize=14)

    axis.legend(loc=line_legend_loc)
    secondary_axis.legend(loc=bar_legend_loc)

    axis.xaxis.set_major_locator(FixedLocator(BASE_X))
    axis.set_xticklabels(X_MAJOR_TICKS)
    axis.set_xlabel(r"$\it{number\ of\ household}$", fontsize=14)

    fig.tight_layout()

    return plt


def plot_total_comprehensive(filename: str, transfer_filename: str, label: str, line_legend_loc: int, bar_legend_loc: int):
    data = parse_data(filename)
    data_transfer = parse_data(transfer_filename)

    fig, axis = plt.subplots()
    secondary_axis = axis.twinx()
    secondary_axis.set_ylim(5, 310)
    axis.set_ylim(0, 150000/Y_BASE)

    secondary_axis.grid(visible=True, which="major", axis="y")
    axis.yaxis.set_minor_locator(MultipleLocator(5000/Y_BASE))
    secondary_axis.yaxis.set_minor_locator(MultipleLocator(10))

    # plot the bars first on secondary axis
    secondary_axis.set_ylabel(r"$\it{data\ transferred\ in\ kB}$", fontsize=14)
    bars_sent = secondary_axis.bar([x - 0.25 / 2 for x in BASE_X], [f / 1000 for f in data_transfer["sent"]],
                                   0.25, label="sent", color="#00BB6a", zorder=2)
    bars_recv = secondary_axis.bar([x + 0.25 / 2 for x in BASE_X], [f / 1000 for f in data_transfer["recv"]],
                                   0.25, label="received", color="#F8B600", hatch="///", edgecolor="#754853A0", zorder=2)

    # plot the line graph after the bars are drawn
    axis.plot([s + 1 for s in range(len(data_transfer["data"]))], data_transfer["mean"], 
              label=label + " transfer", color="#000000", marker="x", linestyle="dashed", zorder=3)
    axis.plot([s + 1 for s in range(len(data["data"]))], data["mean"], 
              label=label + " total" , color="#000000", marker="x", linestyle="solid", zorder=3)

    axis.set_ylabel(r"$\it{time\ in\ s}$", fontsize=14)
    line_legend = axis.legend(loc=line_legend_loc)

    # Draw the secondary axis legend after the lines so it stays on top
    bar_legend = secondary_axis.legend(loc=bar_legend_loc)

    # Make sure the primary axis is on top of the secondary one
    axis.set_zorder(secondary_axis.get_zorder() + 1)  # Increase the zorder of the primary axis
    axis.patch.set_visible(False)  # Hide the background patch of the primary axis

    # Ensure secondary axis legend is drawn last so it's on top
    fig.canvas.draw()  # This forces the elements to be rendered first
    bar_legend.set_zorder(5)  # Ensure the bar legend is on top of everything else

    # Set x-ticks and labels
    axis.xaxis.set_major_locator(FixedLocator(BASE_X))
    axis.set_xticklabels(X_MAJOR_TICKS)
    axis.set_xlabel(r"$\it{number\ of\ household}$", fontsize=14)

    fig.tight_layout()

    return plt


def plot_comprehensive_comparison(filename: str, transfer_filename: str, label1: str, label2: str, line_legend_loc: int, bar_legend_loc: int):
    data1 = parse_data(filename)
    data2 = parse_data(transfer_filename)

    fig, axis = plt.subplots()
    secondary_axis = axis.twinx()
    secondary_axis.set_ylim(0, 600)
    axis.set_ylim(0, 150000/Y_BASE)

    secondary_axis.grid(visible=True, which="major", axis="y")
    axis.yaxis.set_minor_locator(MultipleLocator(5000/Y_BASE))
    secondary_axis.yaxis.set_minor_locator(MultipleLocator(10))

    # plot the bars first on secondary axis
    secondary_axis.set_ylabel(r"$\it{data\ transferred\ in\ kB}$", fontsize=14)
    bars1 = secondary_axis.bar([x - 0.25 / 2 for x in BASE_X], [(f+g) / 1000 for f, g in zip(data1["sent"], data1["recv"])],
                                   0.25, label=label1 + ' (kB)', color="#00BB6a", zorder=2)
    bars2 = secondary_axis.bar([x + 0.25 / 2 for x in BASE_X], [(f+g) / 1000 for f, g in zip(data2["sent"], data2["recv"])],
                                   0.25, label=label2 + ' (kB)', color="#F8B600", hatch="///", edgecolor="#754853A0", zorder=2)

    # plot the line graph after the bars are drawn
    axis.plot([s + 1 for s in range(len(data1["data"]))], data1["mean"], 
              label=label1 + ' (s)', color="#000000", marker="x", linestyle="solid", zorder=3)
    axis.plot([s + 1 for s in range(len(data2["data"]))], data2["mean"], 
              label=label2 + ' (s)', color="#000000", marker="x", linestyle="dashed", zorder=3)

    axis.set_ylabel(r"$\it{time\ in\ s}$", fontsize=14)
    line_legend = axis.legend(loc=line_legend_loc)

    # Draw the secondary axis legend after the lines so it stays on top
    bar_legend = secondary_axis.legend(loc=bar_legend_loc)

    # Make sure the primary axis is on top of the secondary one
    axis.set_zorder(secondary_axis.get_zorder() + 1)  # Increase the zorder of the primary axis
    axis.patch.set_visible(False)  # Hide the background patch of the primary axis

    # Ensure secondary axis legend is drawn last so it's on top
    fig.canvas.draw()  # This forces the elements to be rendered first
    bar_legend.set_zorder(5)  # Ensure the bar legend is on top of everything else

    # Set x-ticks and labels
    axis.xaxis.set_major_locator(FixedLocator(BASE_X))
    axis.set_xticklabels(X_MAJOR_TICKS)
    axis.set_xlabel(r"$\it{number\ of\ household}$", fontsize=14)

    fig.tight_layout()

    return plt
    

def plot_comparison(filename1: str, filename2: str,
                            label1: str, label2: str):
    
    data1 = parse_data(filename1)
    data2 = parse_data(filename2)

    fig, axis = plt.subplots()
    axis.grid(visible=True, which="major", axis="y")
    axis.yaxis.set_minor_locator(MultipleLocator(5000/Y_BASE))
    axis.set_ylim(0, 160000/Y_BASE)

    # plot the line graph after the bars are drawn
    axis.plot([s + 1 for s in range(len(data1["data"]))], data1["mean"], 
              label=label1, color="#000000", marker="x", linestyle="solid", zorder=3)
    axis.plot([s + 1 for s in range(len(data2["data"]))], data2["mean"], 
              label=label2, color="#000000", marker="x", linestyle="dashed", zorder=3)

    axis.xaxis.set_major_locator(FixedLocator(BASE_X))
    axis.set_xticklabels(X_MAJOR_TICKS)

    axis.legend(loc=2)

    plt.xlabel(r"$\it{number\ of\ household}$", fontsize=14)
    plt.ylabel(r"$\it{time\ in\ s}$", fontsize=14)

    fig.tight_layout()

    return plt


def plot_candle_comparison(filename1: str, filename2: str,
                            label1: str, label2: str):
    fig, axis = plt.subplots()
    axis.grid(visible=True, which="major", axis="y")
    axis.yaxis.set_minor_locator(MultipleLocator(5000/Y_BASE))
    axis.set_ylim(0, 160000/Y_BASE)

    def do_plot(data, label: str, color: str, line_style, sym: str):
        bp = axis.boxplot(x=data["data"], widths=0.25, notch=False, patch_artist=True, sym=sym)
        for box in bp["boxes"]:
            box.set_facecolor(color)
            box.set_edgecolor(color)
        for flier in bp["fliers"]:
            flier.set_markerfacecolor(color)
            flier.set_markeredgecolor(color)
        axis.plot([s + 1 for s in range(len(data["data"]))], data["mean"], label=label, color=color,
                  linestyle=line_style)

    do_plot(parse_data(filename1), label1, "#C41F35", "solid", "")
    do_plot(parse_data(filename2), label2, "#30B7AE", "dashed", "")

    axis.xaxis.set_major_locator(FixedLocator(BASE_X))
    axis.set_xticklabels(X_MAJOR_TICKS)

    axis.legend(loc=2)

    plt.xlabel(r"$\it{number\ of\ household}$", fontsize=14)
    plt.ylabel(r"$\it{time\ in\ s}$", fontsize=14)

    fig.tight_layout()

    return plt




if __name__ == '__main__':
    plt.rcParams['figure.figsize'] = (6, 3.5)

    file_naive_total = 'naive.1727353409.csv'
    file_naive_trans = 'naive.1727350527.csv'

    file_recur_total = 'recursive.1727448348.csv'
    file_recur_trans = 'recursive.1727450408.csv'


    plot_time_comprehensive(file_naive_total,
                            file_naive_trans,
                            "naive", "naive transfer").savefig("naive.pdf")
    plot_time_comprehensive(file_recur_total,
                            file_recur_trans,
                            "recursive", "recursive transfer").savefig("recursive.pdf")

    plot_candle_comparison(file_naive_total,
                            file_recur_total,
                            "naive total", "recursive total").savefig("candle-total.pdf")
    plot_candle_comparison(file_naive_trans,
                            file_recur_trans,
                            "naive transfer", "recursive transfer").savefig("candle-transfer.pdf")

    # Commented for now
    plot_transfer_comprehensive(file_naive_trans, "naive transfer", 9, 2).savefig("naive-bytes.pdf")
    plot_transfer_comprehensive(file_recur_trans, "recursive transfer", 2, 1).savefig("recursive-bytes.pdf")

    plot_total_comprehensive(file_naive_total, file_naive_trans, "naive",
                                9, 2).savefig("naive-comparison.pdf")
    plot_total_comprehensive(file_recur_total, file_recur_trans, "recursive",
                                9, 2).savefig("recursive-comparison.pdf")

    plot_comparison(file_naive_total, file_recur_total, "naive", "recursive",
                                ).savefig("total-comparison.pdf")
    plot_comparison(file_naive_trans, file_recur_trans, "naive transfer", "recursive transfer",
                                ).savefig("transfer-comparison.pdf")

    plot_comprehensive_comparison(file_naive_total, file_recur_total, "naive", "recursive",
                                2, 9).savefig("total-comprehensive-comparison.pdf")
    plot_comprehensive_comparison(file_naive_trans, file_recur_trans, "naive", "recursive",
                                2, 9).savefig("trans-comprehensive-comparison.pdf")
