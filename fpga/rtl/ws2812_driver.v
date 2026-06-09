// ============================================================
// ws2812_driver.v
// WS2812 单线时序驱动（50MHz）
// 复用 驱动led参考文件.txt，新增 frame_done / busy 输出
// 每个灯 24bit，顺序 {G,R,B}，MSB first
// ============================================================
module ws2812_driver #(
    parameter LED_NUM = 8
)(
    input  wire                   clk,
    input  wire                   rst_n,
    input  wire [LED_NUM*24-1:0]  led_grb,
    output reg                    ws2812_dout,
    output reg                    frame_done,   // 一帧发送完成脉冲
    output wire                   busy          // 正在发送
);

    // 50MHz: 1clk = 20ns
    localparam [15:0] T0H    = 16'd18;       // 0码高电平 360ns
    localparam [15:0] T1H    = 16'd35;       // 1码高电平 700ns
    localparam [15:0] TBIT   = 16'd63;       // bit周期   1.26us
    localparam [15:0] TRESET = 16'd15000;    // reset低   300us

    localparam S_RESET = 1'b0;
    localparam S_SEND  = 1'b1;

    reg                    state;
    reg [LED_NUM*24-1:0]   data_buf;
    reg [2:0]              led_idx;
    reg [4:0]              bit_idx;
    reg [15:0]             cycle_cnt;
    reg [15:0]             reset_cnt;

    wire [23:0] cur_led_data = data_buf[led_idx*24 +: 24];
    wire        cur_bit      = cur_led_data[23 - bit_idx];   // MSB first
    wire [15:0] high_time    = cur_bit ? T1H : T0H;

    assign busy = (state == S_SEND);

    always @(posedge clk or negedge rst_n) begin
        if (!rst_n) begin
            state       <= S_RESET;
            ws2812_dout <= 1'b0;
            data_buf    <= {LED_NUM*24{1'b0}};
            led_idx     <= 3'd0;
            bit_idx     <= 5'd0;
            cycle_cnt   <= 16'd0;
            reset_cnt   <= 16'd0;
            frame_done  <= 1'b0;
        end else begin
            frame_done <= 1'b0;
            case (state)
                S_RESET: begin
                    ws2812_dout <= 1'b0;
                    if (reset_cnt < TRESET - 1) begin
                        reset_cnt <= reset_cnt + 1'b1;
                    end else begin
                        reset_cnt <= 16'd0;
                        data_buf  <= led_grb;     // 帧开始前锁存，避免发送中变化
                        led_idx   <= 3'd0;
                        bit_idx   <= 5'd0;
                        cycle_cnt <= 16'd0;
                        state     <= S_SEND;
                    end
                end

                S_SEND: begin
                    ws2812_dout <= (cycle_cnt < high_time) ? 1'b1 : 1'b0;
                    if (cycle_cnt < TBIT - 1) begin
                        cycle_cnt <= cycle_cnt + 1'b1;
                    end else begin
                        cycle_cnt <= 16'd0;
                        if (bit_idx < 23) begin
                            bit_idx <= bit_idx + 1'b1;
                        end else begin
                            bit_idx <= 5'd0;
                            if (led_idx < LED_NUM - 1) begin
                                led_idx <= led_idx + 1'b1;
                            end else begin
                                led_idx    <= 3'd0;
                                frame_done <= 1'b1;
                                state      <= S_RESET;
                            end
                        end
                    end
                end

                default: state <= S_RESET;
            endcase
        end
    end

endmodule
