using System.Net.Http;
using System.Text;
using System.Text.Json;
using System.Text.Json.Nodes;
using DigitalWellbeingController.Models;

namespace DigitalWellbeingController.Services;

/// <summary>
/// 跟手机端 App（DigitalWellbeing）通过局域网 HTTP 接口对接。
/// 协议跟手机端的 ViewerActivity 完全一致：
/// - GET  /usage         今日使用数据（含 base64 图标）
/// - GET  /block-config  当前限制规则
/// - POST /block-config  下发新规则，body 必须带 pin 字段
/// </summary>
public class PhoneApiClient
{
    private readonly HttpClient _http = new()
    {
        Timeout = TimeSpan.FromSeconds(6)
    };

    public async Task<(bool ok, UsageResponse? data, string? error)> GetUsageAsync(string hostAndPort)
    {
        try
        {
            var text = await _http.GetStringAsync($"http://{hostAndPort}/usage");
            var root = JsonNode.Parse(text)!.AsObject();

            var granted = root["granted"]?.GetValue<bool>() ?? false;
            var totalMillis = root["totalMillis"]?.GetValue<long>() ?? 0L;

            var apps = new List<AppUsageItem>();
            if (root["apps"] is JsonArray appsArray)
            {
                foreach (var node in appsArray)
                {
                    if (node is not JsonObject obj) continue;
                    apps.Add(new AppUsageItem
                    {
                        PackageName = obj["packageName"]?.GetValue<string>() ?? "",
                        AppLabel = obj["appLabel"]?.GetValue<string>() ?? "",
                        UsageMillis = obj["usageMillis"]?.GetValue<long>() ?? 0L,
                        IconBase64 = obj["icon"]?.GetValue<string>()
                    });
                }
            }

            return (true, new UsageResponse { Granted = granted, TotalMillis = totalMillis, Apps = apps }, null);
        }
        catch (Exception e)
        {
            return (false, null, FriendlyError(e));
        }
    }

    public async Task<(bool ok, RulesResponse? data, string? error)> GetRulesAsync(string hostAndPort)
    {
        try
        {
            var text = await _http.GetStringAsync($"http://{hostAndPort}/block-config");
            var root = JsonNode.Parse(text)!.AsObject();

            var packages = new List<string>();
            if (root["blockedPackages"] is JsonArray arr)
            {
                foreach (var node in arr)
                {
                    var pkg = node?.GetValue<string>();
                    if (!string.IsNullOrEmpty(pkg)) packages.Add(pkg);
                }
            }

            var dailyLimit = root["dailyLimitMinutes"]?.GetValue<int>() ?? 0;
            return (true, new RulesResponse { BlockedPackages = packages, DailyLimitMinutes = dailyLimit }, null);
        }
        catch (Exception e)
        {
            return (false, null, FriendlyError(e));
        }
    }

    /// <summary>下发新规则，必须携带正确的配对 PIN，否则手机端会拒绝（403）</summary>
    public async Task<(bool ok, string? error)> PostRulesAsync(
        string hostAndPort, string pin, IEnumerable<string> blockedPackages, int dailyLimitMinutes)
    {
        try
        {
            var body = new JsonObject
            {
                ["pin"] = pin,
                ["blockedPackages"] = new JsonArray(blockedPackages.Select(p => (JsonNode)p).ToArray()),
                ["dailyLimitMinutes"] = dailyLimitMinutes
            };

            using var content = new StringContent(body.ToJsonString(), Encoding.UTF8, "application/json");
            var response = await _http.PostAsync($"http://{hostAndPort}/block-config", content);

            if (response.IsSuccessStatusCode)
            {
                return (true, null);
            }

            var errorText = await response.Content.ReadAsStringAsync();
            string message;
            try
            {
                var errObj = JsonNode.Parse(errorText)?.AsObject();
                message = errObj?["error"]?.GetValue<string>() ?? $"请求被拒绝（{(int)response.StatusCode}）";
            }
            catch
            {
                message = $"请求被拒绝（{(int)response.StatusCode}）";
            }

            return (false, message);
        }
        catch (Exception e)
        {
            return (false, FriendlyError(e));
        }
    }

    private static string FriendlyError(Exception e)
    {
        if (e is TaskCanceledException) return "连接超时，请确认对方已开启共享且在同一 WiFi";
        if (e is HttpRequestException) return "无法连接，请检查 IP 地址和网络（对方是否在同一 WiFi）";
        return e.Message;
    }
}
