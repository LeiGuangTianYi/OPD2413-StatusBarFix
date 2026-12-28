/*
 * OPD2413 状态栏监视器修复
 * SPDX-License-Identifier: GPL-3.0-or-later
 * 适配对象：a709560839/StatusBarMonitor（作者 jj, GPLv3）
 */
package local.opd2413.sbmfix;
public class Test {
    static void check(boolean condition){ if(!condition)throw new AssertionError(); }
    public static void main(String[] args){
        check(Math.abs(Fix.watts(1767,4375000)+7.730625f)<0.00001);
        check(Math.abs(Fix.watts(-70,4400000)-0.308f)<0.00001);
        check(Fix.watts(0,4400000)==0f);
        check(Float.isNaN(Fix.watts(Integer.MIN_VALUE,4400000)));
        check(Float.isNaN(Fix.watts(200,0)));
        check(Fix.shared("526,222,0",527)[1]==0);
        check(Fix.shared("526,1100,100",527)[0]==1100);
        check(Fix.shared("526,342,65",527)[1]==65);
        check(Fix.shared("526,222,101",527)==null);
        check(Fix.shared("526,222,3",531)==null);
        check(Fix.shared("528,222,3",527)==null);
        check(Fix.shared("x,-1,3",527)==null);
        check(Fix.shared("",527)==null);
        System.out.println("13 checks passed");
    }
}
