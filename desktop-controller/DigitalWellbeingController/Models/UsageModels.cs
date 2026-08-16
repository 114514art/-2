using System.Collections.ObjectModel;
using System.ComponentModel;
using System.Runtime.CompilerServices;

namespace DigitalWellbeingController.Models;

/// <summary>
/// 对应手机端 /usage 接口返回的一条应用使用记录，
/// 同时承担界面展示状态（是否被限制），实现 INotifyPropertyChanged 方便列表实时刷新按钮文字。
/// </summary>
public class AppUsageItem : INotifyPropertyChanged
{
    public string PackageName { get; set; } = "";
    public string AppLabel { get; set; } = "";
    public long UsageMillis { get; set; }
    public string? IconBase64 { get; set; }

    public string UsageText
    {
        get
        {
            var totalMinutes = UsageMillis / 60000;
            var hours = totalMinutes / 60;
            var minutes = totalMinutes % 60;
            if (hours > 0) return $"{hours}小时{minutes}分钟";
            if (minutes > 0) return $"{minutes}分钟";
            return "不到1分钟";
        }
    }

    private bool _isBlocked;
    public bool IsBlocked
    {
        get => _isBlocked;
        set
        {
            if (_isBlocked == value) return;
            _isBlocked = value;
            OnPropertyChanged();
            OnPropertyChanged(nameof(ToggleButtonText));
        }
    }

    public string ToggleButtonText => IsBlocked ? "已限制" : "限制";

    public event PropertyChangedEventHandler? PropertyChanged;
    private void OnPropertyChanged([CallerMemberName] string? name = null) =>
        PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(name));
}

/// <summary>对应 /usage 接口的整体响应</summary>
public class UsageResponse
{
    public bool Granted { get; set; }
    public List<AppUsageItem> Apps { get; set; } = new();
    public long TotalMillis { get; set; }
}

/// <summary>对应 /block-config 接口 GET 的响应</summary>
public class RulesResponse
{
    public List<string> BlockedPackages { get; set; } = new();
    public int DailyLimitMinutes { get; set; }
}
