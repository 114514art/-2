using System.Collections.ObjectModel;
using System.Windows;
using System.Windows.Controls;
using DigitalWellbeingController.Models;
using DigitalWellbeingController.Services;

namespace DigitalWellbeingController;

public partial class MainWindow : Window
{
    private readonly PhoneApiClient _api = new();
    private readonly ObservableCollection<AppUsageItem> _items = new();

    /// <summary>最近一次成功连接的地址，后续下发规则直接复用</summary>
    private string? _currentHost;

    public MainWindow()
    {
        InitializeComponent();
        ListApps.ItemsSource = _items;
    }

    private async void BtnFetch_Click(object sender, RoutedEventArgs e)
    {
        var host = TxtHost.Text.Trim();
        if (string.IsNullOrEmpty(host))
        {
            TxtStatus.Text = "请输入对方手机的局域网地址";
            return;
        }

        TxtStatus.Text = "正在查询…";
        BtnFetch.IsEnabled = false;

        var (ok, data, error) = await _api.GetUsageAsync(host);

        if (!ok || data == null)
        {
            TxtStatus.Text = $"查询失败：{error}";
            BtnFetch.IsEnabled = true;
            return;
        }

        if (!data.Granted)
        {
            TxtStatus.Text = "对方尚未开启使用情况访问权限";
            BtnFetch.IsEnabled = true;
            return;
        }

        TxtStatus.Text = "";
        _currentHost = host;

        var totalMinutes = data.TotalMillis / 60000;
        var hours = totalMinutes / 60;
        var minutes = totalMinutes % 60;
        TxtTotalUsage.Text = hours > 0 ? $"{hours}小时{minutes}分钟" : $"{minutes}分钟";

        // 拉一下对方现有规则，让"限制/已限制"按钮状态和实际情况对上
        var (rulesOk, rules, _) = await _api.GetRulesAsync(host);
        var blockedSet = rulesOk && rules != null
            ? new HashSet<string>(rules.BlockedPackages)
            : new HashSet<string>();

        if (rulesOk && rules != null)
        {
            TxtDailyLimit.Text = rules.DailyLimitMinutes > 0 ? rules.DailyLimitMinutes.ToString() : "";
        }

        _items.Clear();
        foreach (var app in data.Apps)
        {
            app.IsBlocked = blockedSet.Contains(app.PackageName);
            _items.Add(app);
        }

        BtnFetch.IsEnabled = true;
    }

    private async void BtnToggleBlock_Click(object sender, RoutedEventArgs e)
    {
        if (_currentHost == null)
        {
            TxtRuleStatus.Text = "请先连接查询一次";
            return;
        }

        var button = (Button)sender;
        var packageName = (string)button.Tag;
        var item = _items.FirstOrDefault(i => i.PackageName == packageName);
        if (item == null) return;

        var willBlock = !item.IsBlocked;
        item.IsBlocked = willBlock; // 先本地即时反馈

        var (ok, error) = await SendCurrentRulesAsync();
        if (ok)
        {
            TxtRuleStatus.Text = willBlock ? $"已限制：{item.AppLabel}" : $"已取消限制：{item.AppLabel}";
        }
        else
        {
            item.IsBlocked = !willBlock; // 失败回滚
            TxtRuleStatus.Text = $"操作失败：{error}";
        }
    }

    private async void BtnUpdateLimit_Click(object sender, RoutedEventArgs e)
    {
        if (_currentHost == null)
        {
            TxtRuleStatus.Text = "请先连接查询一次";
            return;
        }

        var (ok, error) = await SendCurrentRulesAsync();
        var limitText = TxtDailyLimit.Text.Trim();
        TxtRuleStatus.Text = ok
            ? (string.IsNullOrEmpty(limitText) || limitText == "0"
                ? "已更新：不限制每日总时长"
                : $"已更新：每日上限 {limitText} 分钟")
            : $"更新失败：{error}";
    }

    /// <summary>把当前列表里"已限制"的应用 + 每日上限输入框的值，整体下发给手机</summary>
    private async Task<(bool ok, string? error)> SendCurrentRulesAsync()
    {
        if (_currentHost == null) return (false, "尚未连接");

        var pin = TxtPin.Text.Trim();
        if (string.IsNullOrEmpty(pin))
        {
            return (false, "请输入对方手机上显示的配对 PIN");
        }

        var blockedPackages = _items.Where(i => i.IsBlocked).Select(i => i.PackageName);
        var limitText = TxtDailyLimit.Text.Trim();
        var dailyLimit = int.TryParse(limitText, out var parsed) ? parsed : 0;

        return await _api.PostRulesAsync(_currentHost, pin, blockedPackages, dailyLimit);
    }
}
